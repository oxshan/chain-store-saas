package com.chainstore.mock.wechatpay;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 接口层公共部分：校验请求的 {@code Authorization}（WECHATPAY2-SHA256-RSA2048）、给应答签名、统一的错误应答。
 *
 * <p>错误应答的格式与微信支付一致：HTTP 4xx / 5xx + {@code {"code":"PARAM_ERROR","message":"…"}}。
 */
@Component
public class ApiSupport {

    public static final String SCHEMA = "WECHATPAY2-SHA256-RSA2048";
    private static final Pattern AUTH_FIELD = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final DateTimeFormatter RFC3339 = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final JsonMapper json;
    private final Clock clock;

    public ApiSupport(WechatPayProperties properties, WechatPayCrypto crypto, JsonMapper json, Clock clock) {
        this.properties = properties;
        this.crypto = crypto;
        this.json = json;
        this.clock = clock;
    }

    /** 接口报错：带 HTTP 状态码和微信支付风格的错误码。 */
    public static class ApiException extends RuntimeException {

        private final HttpStatus status;
        private final String code;

        public ApiException(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public HttpStatus status() {
            return status;
        }

        public String code() {
            return code;
        }
    }

    public static ApiException paramError(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "PARAM_ERROR", message);
    }

    /**
     * 校验请求签名。签名串：{@code 方法\nURL（含 query，不含域名）\n时间戳\n随机串\n报文主体\n}。
     *
     * @throws ApiException 401 SIGN_ERROR
     */
    public void authenticate(HttpServletRequest request, byte[] body) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(SCHEMA + " ")) {
            throw signError("缺少 Authorization 或认证类型不是 " + SCHEMA);
        }
        Map<String, String> fields = new HashMap<>();
        Matcher matcher = AUTH_FIELD.matcher(header.substring(SCHEMA.length()));
        while (matcher.find()) {
            fields.put(matcher.group(1), matcher.group(2));
        }
        String mchid = fields.get("mchid");
        String nonce = fields.get("nonce_str");
        String timestamp = fields.get("timestamp");
        String serial = fields.get("serial_no");
        String signature = fields.get("signature");
        if (mchid == null || nonce == null || timestamp == null || serial == null || signature == null) {
            throw signError("Authorization 缺少 mchid / nonce_str / timestamp / serial_no / signature");
        }
        if (!properties.spMchid().equals(mchid)) {
            throw signError("商户号 " + mchid + " 不存在");
        }
        if (!crypto.merchantSerial().equalsIgnoreCase(serial)) {
            throw signError("商户证书序列号不正确");
        }
        long seconds;
        try {
            seconds = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw signError("时间戳格式不正确");
        }
        if (Duration.between(Instant.ofEpochSecond(seconds), clock.instant()).abs().compareTo(properties.timestampTolerance()) > 0) {
            throw signError("时间戳已过期");
        }
        String url = request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
        if (!crypto.verifyRequest(request.getMethod(), url, timestamp, nonce, body, signature)) {
            throw signError("签名错误");
        }
    }

    /** 带平台签名的应答。body 为 null 时是 204。 */
    public ResponseEntity<byte[]> respond(HttpStatus status, Object body) {
        byte[] bytes = body == null ? new byte[0] : json.writeValueAsBytes(body);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = crypto.randomNonce(32);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .header("Request-ID", UUID.randomUUID().toString().replace("-", "").toUpperCase())
                .header("Wechatpay-Serial", crypto.platformSerial())
                .header("Wechatpay-Timestamp", timestamp)
                .header("Wechatpay-Nonce", nonce)
                .header("Wechatpay-Signature", crypto.signResponse(timestamp, nonce, bytes))
                .header("Wechatpay-Signature-Type", SCHEMA);
        if (body == null) {
            return builder.build();
        }
        return builder.contentType(MediaType.APPLICATION_JSON).body(bytes);
    }

    public ResponseEntity<byte[]> error(ApiException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.code());
        body.put("message", e.getMessage());
        return respond(e.status(), body);
    }

    public LocalDateTime now() {
        return now(clock);
    }

    /** 当前时间，截到毫秒：数据库列是 DATETIME(3)，带着微秒去比较会出现"刚写进去的时间比现在还晚"。 */
    public static LocalDateTime now(Clock clock) {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    /** RFC 3339，例如 {@code 2026-12-15T16:30:00+08:00}。 */
    public static String rfc3339(LocalDateTime time) {
        return time == null ? null : time.truncatedTo(ChronoUnit.SECONDS).atZone(WechatPayApplication.ZONE).toOffsetDateTime().format(RFC3339);
    }

    public static LocalDateTime parseRfc3339(String text, String field) {
        try {
            return OffsetDateTime.parse(text, RFC3339).atZoneSameInstant(WechatPayApplication.ZONE).toLocalDateTime();
        } catch (DateTimeParseException e) {
            throw paramError(field + " 不是 RFC 3339 格式");
        }
    }

    // ---- JSON 取值 ----

    public static String requiredText(JsonNode node, String field, int maxLength) {
        String value = optionalText(node, field, maxLength);
        if (value == null) {
            throw paramError("缺少参数 " + field);
        }
        return value;
    }

    public static String optionalText(JsonNode node, String field, int maxLength) {
        JsonNode value = at(node, field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw paramError(field + " 必须是字符串");
        }
        String text = value.asString();
        if (text.isEmpty()) {
            return null;
        }
        if (text.length() > maxLength) {
            throw paramError(field + " 长度不能超过 " + maxLength);
        }
        return text;
    }

    public static long requiredAmount(JsonNode node, String field) {
        JsonNode value = at(node, field);
        if (value == null || value.isNull()) {
            throw paramError("缺少参数 " + field);
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw paramError(field + " 必须是整数（单位：分）");
        }
        long amount = value.asLong();
        if (amount <= 0) {
            throw paramError(field + " 必须大于 0");
        }
        return amount;
    }

    /** 按 {@code a.b.c} 逐层取；中间缺了返回 null。 */
    private static JsonNode at(JsonNode node, String path) {
        JsonNode current = node;
        for (String part : path.split("\\.")) {
            if (current == null || !current.isObject()) {
                return null;
            }
            current = current.get(part);
        }
        return current;
    }

    private static ApiException signError(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SIGN_ERROR", message);
    }
}
