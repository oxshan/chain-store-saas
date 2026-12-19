package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.config.WechatPayProperties;
import com.chainstore.payment.service.SubMerchantRegistrar;
import com.chainstore.platform.api.SubMerchantAllocator;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 对接微信支付模拟服务（{@code mock-services/wechatpay}）的子商户号分配与存量补登记实现。
 *
 * <ul>
 *   <li>调用 {@code POST /mock/v1/sub-merchants}，按官方 APIv3 规则使用商户私钥对请求签名；</li>
 *   <li>对 2xx 应答校验平台证书序列号、时间窗与签名，验签失败按 {@link PaymentErrorCode#CHANNEL_UNAVAILABLE} 拒绝；</li>
 *   <li>{@link #allocate(String)} 分配新的 10 位数字子商户号；{@link #ensureRegistered(String, String)} 幂等补登记存量占位子商户号。</li>
 * </ul>
 */
public class WechatMockSubMerchantAllocator implements SubMerchantAllocator, SubMerchantRegistrar {

    private static final Logger log = LoggerFactory.getLogger(WechatMockSubMerchantAllocator.class);
    private static final String SCHEMA = "WECHATPAY2-SHA256-RSA2048";
    private static final String SUB_MERCHANTS_PATH = "/mock/v1/sub-merchants";
    private static final int MAX_NAME_LENGTH = 64;

    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final String baseUrl;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public WechatMockSubMerchantAllocator(WechatPayProperties properties, JsonMapper json, Clock clock) {
        if (isBlank(properties.baseUrl())) {
            throw new IllegalStateException("chainstore.payment.wechat.base-url（环境变量 WECHATPAY_BASE_URL）未配置");
        }
        if (isBlank(properties.spMchid())) {
            throw new IllegalStateException("chainstore.payment.wechat.sp-mchid（环境变量 WECHATPAY_SP_MCHID）未配置");
        }
        this.properties = properties;
        this.crypto = new WechatPayCrypto(properties);
        this.baseUrl = properties.baseUrl().trim().replaceAll("/+$", "");
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    @Override
    public String allocate(String shopCode) {
        if (isBlank(shopCode)) {
            throw new IllegalArgumentException("shopCode 不能为空");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", normalizeName(shopCode));
        JsonNode response = postSubMerchants(body);
        return extractSubMchid(response);
    }

    @Override
    public void ensureRegistered(String subMchid, String name) {
        if (isBlank(subMchid)) {
            throw new IllegalArgumentException("subMchid 不能为空");
        }
        String trimmedSubMchid = subMchid.trim();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", normalizeName(isBlank(name) ? trimmedSubMchid : name));
        body.put("sub_mchid", trimmedSubMchid);
        JsonNode response = postSubMerchants(body);
        extractSubMchid(response);
    }

    private JsonNode postSubMerchants(Map<String, Object> body) {
        byte[] bytes = json.writeValueAsBytes(body);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "").toUpperCase();
        String authorization = SCHEMA + " mchid=\"" + properties.spMchid() + "\",nonce_str=\"" + nonce + "\",signature=\""
                + crypto.signRequest("POST", SUB_MERCHANTS_PATH, timestamp, nonce, bytes) + "\",timestamp=\"" + timestamp
                + "\",serial_no=\"" + crypto.merchantSerial() + "\"";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + SUB_MERCHANTS_PATH))
                .timeout(properties.timeout())
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", "chain-store-saas")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            log.warn("微信支付 POST {} 请求失败：{}", SUB_MERCHANTS_PATH, e.toString());
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw failure(status, response.body());
        }
        String reason = verifyPlatformSignature(
                response.headers().firstValue("Wechatpay-Serial").orElse(null),
                response.headers().firstValue("Wechatpay-Timestamp").orElse(null),
                response.headers().firstValue("Wechatpay-Nonce").orElse(null),
                response.headers().firstValue("Wechatpay-Signature").orElse(null),
                response.body()).orElse(null);
        if (reason != null) {
            log.error("微信支付 POST {} 的应答验签失败：{}", SUB_MERCHANTS_PATH, reason);
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        if (response.body().length == 0) {
            log.error("微信支付 POST {} 的应答体为空", SUB_MERCHANTS_PATH);
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        try {
            return json.readTree(response.body());
        } catch (JacksonException e) {
            log.error("微信支付 POST {} 的应答不是合法的 JSON", SUB_MERCHANTS_PATH);
            throw BizException.withCause(PaymentErrorCode.CHANNEL_UNAVAILABLE, e);
        }
    }

    private BizException failure(int status, byte[] body) {
        String code = "";
        String message = "";
        try {
            JsonNode error = json.readTree(body);
            if (error != null && error.isObject()) {
                code = error.hasNonNull("code") ? error.get("code").asString() : "";
                message = error.hasNonNull("message") ? error.get("message").asString() : "";
            }
        } catch (JacksonException e) {
            // 非 JSON 应答按状态码兜底
        }
        log.warn("微信支付 POST {} 返回 HTTP {} {}：{}", SUB_MERCHANTS_PATH, status, code, abbreviate(message));
        PaymentErrorCode errorCode = switch (code) {
            case "SIGN_ERROR", "FREQUENCY_LIMITED", "SYSTEM_ERROR" -> PaymentErrorCode.CHANNEL_UNAVAILABLE;
            default -> status >= 500 || status == 401 || status == 429 ? PaymentErrorCode.CHANNEL_UNAVAILABLE
                    : PaymentErrorCode.CHANNEL_REQUEST_REJECTED;
        };
        return new BizException(errorCode);
    }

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
        if (Duration.between(Instant.ofEpochSecond(seconds), clock.instant()).abs()
                .compareTo(properties.timestampTolerance()) > 0) {
            return Optional.of("时间戳超出允许的偏差");
        }
        if (!crypto.verifyPlatformSignature(timestamp.trim(), nonce, body, signature)) {
            return Optional.of("签名不正确");
        }
        return Optional.empty();
    }

    private static String extractSubMchid(JsonNode response) {
        JsonNode value = response == null ? null : response.get("sub_mchid");
        if (value == null || value.isNull() || !value.isString() || value.asString().isBlank()) {
            log.error("微信支付 POST {} 的应答缺少 sub_mchid", SUB_MERCHANTS_PATH);
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        return value.asString();
    }

    private static String normalizeName(String raw) {
        String trimmed = raw.trim();
        return trimmed.length() > MAX_NAME_LENGTH ? trimmed.substring(0, MAX_NAME_LENGTH) : trimmed;
    }

    private static String abbreviate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
