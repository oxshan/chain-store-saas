package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.config.WechatPayProperties;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 微信支付 APIv3 服务商模式（平台 = 服务商 {@code sp_mchid}，商户 = 子商户 {@code sub_mchid}）。
 *
 * <ul>
 *   <li>每个请求带 {@code Authorization: WECHATPAY2-SHA256-RSA2048 mchid,nonce_str,signature,timestamp,serial_no}；</li>
 *   <li>每个成功应答都验签（平台证书序列号、5 分钟时间窗、签名），验不过当作渠道不可用，不使用应答内容；</li>
 *   <li>回调先验签、再解密，任何一步不过都抛 {@link PaymentErrorCode#NOTIFICATION_INVALID}。</li>
 * </ul>
 */
public class WechatPartnerChannel implements PaymentChannel {

    private static final Logger log = LoggerFactory.getLogger(WechatPartnerChannel.class);
    private static final String SCHEMA = "WECHATPAY2-SHA256-RSA2048";
    private static final String ALGORITHM = "AEAD_AES_256_GCM";
    /** 微信支付的时间一律按北京时间解释，和实体里 LocalDateTime 的含义一致。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter RFC3339 = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final String baseUrl;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public WechatPartnerChannel(WechatPayProperties properties, JsonMapper json, Clock clock) {
        if (isBlank(properties.baseUrl())) {
            throw new IllegalStateException("chainstore.payment.wechat.base-url（环境变量 WECHATPAY_BASE_URL）未配置");
        }
        if (isBlank(properties.spMchid())) {
            throw new IllegalStateException("chainstore.payment.wechat.sp-mchid（环境变量 WECHATPAY_SP_MCHID）未配置");
        }
        if (isBlank(properties.spAppid())) {
            throw new IllegalStateException("chainstore.payment.wechat.sp-appid（环境变量 WECHATPAY_SP_APPID）未配置");
        }
        this.properties = properties;
        this.crypto = new WechatPayCrypto(properties);
        this.baseUrl = properties.baseUrl().trim().replaceAll("/+$", "");
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    // ---- 下单 ----

    @Override
    public PrepayResult prepay(PrepayCommand command) {
        requireText(command.subMerchantId(), "subMerchantId");
        requireText(command.payNo(), "payNo");
        requireText(command.description(), "description");
        requireText(command.notifyUrl(), "notifyUrl");
        requirePositive(command.totalAmount(), "totalAmount");
        if (command.scene() == null) {
            throw new IllegalArgumentException("scene 不能为空");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sp_appid", properties.spAppid());
        body.put("sp_mchid", properties.spMchid());
        body.put("sub_mchid", command.subMerchantId());
        body.put("description", command.description());
        body.put("out_trade_no", command.payNo());
        if (command.expireAt() != null) {
            body.put("time_expire", rfc3339(command.expireAt()));
        }
        if (!isBlank(command.attach())) {
            body.put("attach", command.attach());
        }
        body.put("notify_url", command.notifyUrl());
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", command.totalAmount());
        amount.put("currency", "CNY");
        body.put("amount", amount);

        if (command.scene() == PayScene.H5) {
            requireText(command.payerClientIp(), "payerClientIp");
            Map<String, Object> scene = new LinkedHashMap<>();
            scene.put("payer_client_ip", command.payerClientIp());
            scene.put("h5_info", Map.of("type", "Wap"));
            body.put("scene_info", scene);
            JsonNode response = send("POST", "/v3/pay/partner/transactions/h5", body, Operation.PREPAY);
            return read(() -> new PrepayResult(text(response, "h5_url"), null));
        }
        requireText(command.payerOpenId(), "payerOpenId");
        body.put("payer", Map.of("sp_openid", command.payerOpenId()));
        if (!isBlank(command.payerClientIp())) {
            body.put("scene_info", Map.of("payer_client_ip", command.payerClientIp()));
        }
        JsonNode response = send("POST", "/v3/pay/partner/transactions/jsapi", body, Operation.PREPAY);
        return read(() -> new PrepayResult(null, text(response, "prepay_id")));
    }

    // ---- 查单、关单 ----

    @Override
    public ChannelOrder queryOrder(String subMerchantId, String payNo) {
        requireText(subMerchantId, "subMerchantId");
        requireText(payNo, "payNo");
        String url = "/v3/pay/partner/transactions/out-trade-no/" + encode(payNo)
                + "?sp_mchid=" + encode(properties.spMchid()) + "&sub_mchid=" + encode(subMerchantId);
        JsonNode response = send("GET", url, null, Operation.QUERY_ORDER);
        return read(() -> order(response));
    }

    @Override
    public void closeOrder(String subMerchantId, String payNo) {
        requireText(subMerchantId, "subMerchantId");
        requireText(payNo, "payNo");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sp_mchid", properties.spMchid());
        body.put("sub_mchid", subMerchantId);
        send("POST", "/v3/pay/partner/transactions/out-trade-no/" + encode(payNo) + "/close", body, Operation.CLOSE_ORDER);
    }

    // ---- 退款 ----

    @Override
    public ChannelRefund refund(RefundCommand command) {
        requireText(command.subMerchantId(), "subMerchantId");
        requireText(command.payNo(), "payNo");
        requireText(command.refundNo(), "refundNo");
        requireText(command.notifyUrl(), "notifyUrl");
        requirePositive(command.refundAmount(), "refundAmount");
        requirePositive(command.totalAmount(), "totalAmount");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sub_mchid", command.subMerchantId());
        body.put("out_trade_no", command.payNo());
        body.put("out_refund_no", command.refundNo());
        if (!isBlank(command.reason())) {
            body.put("reason", command.reason());
        }
        body.put("notify_url", command.notifyUrl());
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("refund", command.refundAmount());
        amount.put("total", command.totalAmount());
        amount.put("currency", "CNY");
        body.put("amount", amount);
        JsonNode response = send("POST", "/v3/refund/domestic/refunds", body, Operation.REFUND);
        return read(() -> refund(response, command.subMerchantId(), "status"));
    }

    @Override
    public ChannelRefund queryRefund(String subMerchantId, String refundNo) {
        requireText(subMerchantId, "subMerchantId");
        requireText(refundNo, "refundNo");
        String url = "/v3/refund/domestic/refunds/" + encode(refundNo) + "?sub_mchid=" + encode(subMerchantId);
        JsonNode response = send("GET", url, null, Operation.QUERY_REFUND);
        return read(() -> refund(response, subMerchantId, "status"));
    }

    // ---- 回调 ----

    @Override
    public ChannelNotification parseNotification(NotificationRequest request) {
        if (request == null || isBlank(request.serial()) || isBlank(request.timestamp()) || isBlank(request.nonce())
                || isBlank(request.signature()) || request.body() == null) {
            throw invalidNotification("缺少签名请求头或请求体", null);
        }
        byte[] body = request.body().getBytes(StandardCharsets.UTF_8);
        verifyPlatformSignature(request.serial(), request.timestamp(), request.nonce(), request.signature(), body)
                .ifPresent(reason -> {
                    throw invalidNotification(reason, null);
                });
        try {
            JsonNode envelope = json.readTree(body);
            JsonNode resource = envelope.get("resource");
            if (resource == null || !ALGORITHM.equals(text(resource, "algorithm"))) {
                throw invalidNotification("不支持的加密算法", null);
            }
            String associatedData = resource.hasNonNull("associated_data") ? resource.get("associated_data").asString() : "";
            JsonNode plain = json.readTree(crypto.decrypt(text(resource, "ciphertext"), text(resource, "nonce"), associatedData));
            String id = text(envelope, "id");
            String eventType = text(envelope, "event_type");
            if (eventType.startsWith("TRANSACTION.")) {
                return new ChannelNotification(id, ChannelNotification.Type.PAYMENT, order(plain), null);
            }
            if (eventType.startsWith("REFUND.")) {
                if (!text(plain, "sp_mchid").equals(properties.spMchid())) {
                    throw invalidNotification("退款通知服务商号不匹配", null);
                }
                return new ChannelNotification(id, ChannelNotification.Type.REFUND, null,
                        refund(plain, text(plain, "sub_mchid"), "refund_status"));
            }
            throw invalidNotification("不认识的通知类型 " + eventType, null);
        } catch (GeneralSecurityException e) {
            throw invalidNotification("解密失败", e);
        } catch (JacksonException | MalformedResponseException e) {
            throw invalidNotification("报文格式不正确", e);
        }
    }

    // ---- 请求与应答 ----

    /** 调用的是哪个接口：同一个渠道错误码在不同接口下含义不同。 */
    private enum Operation { PREPAY, QUERY_ORDER, CLOSE_ORDER, REFUND, QUERY_REFUND }

    /** 应答里缺字段、类型不对、时间格式不对。 */
    private static final class MalformedResponseException extends RuntimeException {
        MalformedResponseException(String message) {
            super(message);
        }
    }

    /**
     * 签名、发送、验签。
     *
     * @return 应答报文；204 时为 null
     */
    private JsonNode send(String method, String url, Map<String, Object> body, Operation operation) {
        byte[] bytes = body == null ? new byte[0] : json.writeValueAsBytes(body);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "").toUpperCase();
        String authorization = SCHEMA + " mchid=\"" + properties.spMchid() + "\",nonce_str=\"" + nonce + "\",signature=\""
                + crypto.signRequest(method, url, timestamp, nonce, bytes) + "\",timestamp=\"" + timestamp + "\",serial_no=\""
                + crypto.merchantSerial() + "\"";
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + url)).timeout(properties.timeout())
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .header("User-Agent", "chain-store-saas");
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofByteArray(bytes));
        }
        HttpResponse<byte[]> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            log.warn("微信支付 {} {} 请求失败：{}", method, path(url), e.toString());
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw failure(method, url, status, response.body(), operation);
        }
        // 成功的应答必须验签：防止中间人伪造"下单成功 / 已支付"
        String reason = verifyPlatformSignature(response.headers().firstValue("Wechatpay-Serial").orElse(null),
                response.headers().firstValue("Wechatpay-Timestamp").orElse(null),
                response.headers().firstValue("Wechatpay-Nonce").orElse(null),
                response.headers().firstValue("Wechatpay-Signature").orElse(null), response.body()).orElse(null);
        if (reason != null) {
            log.error("微信支付 {} {} 的应答验签失败：{}", method, path(url), reason);
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        if (response.body().length == 0) {
            return null;
        }
        try {
            return json.readTree(response.body());
        } catch (JacksonException e) {
            log.error("微信支付 {} {} 的应答不是合法的 JSON", method, path(url));
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        }
    }

    /** 把渠道的错误应答（{@code {"code":"…","message":"…"}}）转成业务异常。渠道的原始信息只进日志。 */
    private BizException failure(String method, String url, int status, byte[] body, Operation operation) {
        String code = "";
        String message = "";
        try {
            JsonNode error = json.readTree(body);
            if (error != null && error.isObject()) {
                code = error.hasNonNull("code") ? error.get("code").asString() : "";
                message = error.hasNonNull("message") ? error.get("message").asString() : "";
            }
        } catch (JacksonException e) {
            // 不是 JSON（网关错误页等）：按状态码处理
        }
        log.warn("微信支付 {} {} 返回 HTTP {} {}：{}", method, path(url), status, code, abbreviate(message));
        PaymentErrorCode errorCode = switch (code) {
            case "ORDERPAID" -> PaymentErrorCode.CHANNEL_ORDER_PAID;
            case "ORDER_CLOSED", "ORDERCLOSED" -> PaymentErrorCode.CHANNEL_ORDER_CLOSED;
            case "ORDER_NOT_EXIST", "ORDERNOTEXIST" -> PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND;
            case "RESOURCE_NOT_EXISTS" -> operation == Operation.QUERY_REFUND ? PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND
                    : PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND;
            // 签名错误说明证书 / 密钥配置有问题；限流和 5xx 稍后重试可能成功
            case "SIGN_ERROR", "FREQUENCY_LIMITED", "SYSTEM_ERROR" -> PaymentErrorCode.CHANNEL_UNAVAILABLE;
            default -> status >= 500 || status == 401 || status == 429 ? PaymentErrorCode.CHANNEL_UNAVAILABLE
                    : PaymentErrorCode.CHANNEL_REQUEST_REJECTED;
        };
        return new BizException(errorCode);
    }

    /** @return 验签通过返回 empty，否则是失败原因 */
    private Optional<String> verifyPlatformSignature(String serial, String timestamp, String nonce, String signature,
            byte[] body) {
        if (serial == null || timestamp == null || nonce == null || signature == null) {
            return Optional.of("缺少 Wechatpay-* 签名头");
        }
        if (!crypto.platformSerial().equalsIgnoreCase(serial.trim())) {
            return Optional.of("平台证书序列号不匹配");
        }
        long seconds;
        try {
            seconds = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException e) {
            return Optional.of("时间戳格式不正确");
        }
        if (Duration.between(Instant.ofEpochSecond(seconds), clock.instant()).abs().compareTo(properties.timestampTolerance()) > 0) {
            return Optional.of("时间戳超出允许的偏差");
        }
        if (!crypto.verifyPlatformSignature(timestamp.trim(), nonce, body, signature)) {
            return Optional.of("签名不正确");
        }
        return Optional.empty();
    }

    // ---- 报文转换 ----

    /** 解读应答；应答里缺字段或格式不对时不猜，按渠道不可用处理。 */
    private static <T> T read(Supplier<T> conversion) {
        try {
            return conversion.get();
        } catch (MalformedResponseException e) {
            log.error("微信支付的应答格式不正确：{}", e.getMessage());
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
    }

    private ChannelOrder order(JsonNode node) {
        String channelStatus = text(node, "trade_state");
        ChannelTradeStatus status = switch (channelStatus) {
            case "SUCCESS", "REFUND" -> ChannelTradeStatus.PAID;
            case "CLOSED", "REVOKED" -> ChannelTradeStatus.CLOSED;
            // NOTPAY、USERPAYING、PAYERROR，以及以后新增的状态：都不能当作已支付
            default -> ChannelTradeStatus.NOT_PAID;
        };
        JsonNode amount = node.get("amount");
        if (amount == null) {
            throw new MalformedResponseException("缺少 amount");
        }
        boolean paid = status == ChannelTradeStatus.PAID;
        return new ChannelOrder(text(node, "sub_mchid"), text(node, "out_trade_no"),
                paid ? text(node, "transaction_id") : optionalText(node, "transaction_id"), status, channelStatus,
                amount(amount, "total"), paid ? Long.valueOf(amount(amount, "payer_total")) : null,
                paid ? time(text(node, "success_time")) : null, optionalText(node, "attach"));
    }

    private ChannelRefund refund(JsonNode node, String subMerchantId, String statusField) {
        String channelStatus = text(node, statusField);
        ChannelRefundStatus status;
        try {
            status = ChannelRefundStatus.valueOf(channelStatus);
        } catch (IllegalArgumentException e) {
            throw new MalformedResponseException("不认识的退款状态 " + channelStatus);
        }
        JsonNode amount = node.get("amount");
        if (amount == null) {
            throw new MalformedResponseException("缺少 amount");
        }
        String successTime = optionalText(node, "success_time");
        return new ChannelRefund(subMerchantId, text(node, "out_trade_no"), text(node, "out_refund_no"), text(node, "refund_id"),
                text(node, "transaction_id"), status, amount(amount, "refund"), amount(amount, "total"),
                status == ChannelRefundStatus.SUCCESS && successTime != null ? time(successTime) : null);
    }

    private static String text(JsonNode node, String field) {
        String value = optionalText(node, field);
        if (value == null) {
            throw new MalformedResponseException("缺少 " + field);
        }
        return value;
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || !value.isString() || value.asString().isEmpty() ? null : value.asString();
    }

    private static long amount(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new MalformedResponseException(field + " 不是整数");
        }
        return value.asLong();
    }

    private static LocalDateTime time(String text) {
        try {
            return OffsetDateTime.parse(text, RFC3339).atZoneSameInstant(ZONE).toLocalDateTime();
        } catch (DateTimeParseException e) {
            throw new MalformedResponseException("时间格式不正确");
        }
    }

    private static String rfc3339(LocalDateTime time) {
        return time.truncatedTo(ChronoUnit.SECONDS).atZone(ZONE).toOffsetDateTime().format(RFC3339);
    }

    private static BizException invalidNotification(String reason, Throwable cause) {
        log.warn("微信支付回调被拒绝：{}", reason);
        return cause == null ? new BizException(PaymentErrorCode.NOTIFICATION_INVALID)
                : BizException.withCause(PaymentErrorCode.NOTIFICATION_INVALID, cause);
    }

    /** 路径和 query 里的值都做 URL 编码（单号里允许出现 {@code |*@}）；签名用的就是编码后的 URL。 */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** 日志里只留路径，不带 query。 */
    private static String path(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }

    private static String abbreviate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    private static void requireText(String value, String name) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(name + " 不能为空");
        }
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " 必须大于 0");
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
