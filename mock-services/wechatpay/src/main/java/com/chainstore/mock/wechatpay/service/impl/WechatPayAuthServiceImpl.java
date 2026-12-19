package com.chainstore.mock.wechatpay.service.impl;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import com.chainstore.mock.wechatpay.service.ApiException;
import com.chainstore.mock.wechatpay.service.WechatPayAuthService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** {@link WechatPayAuthService} 实现。 */
@Service
public class WechatPayAuthServiceImpl implements WechatPayAuthService {

    private static final Pattern AUTH_FIELD = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final JsonMapper json;
    private final Clock clock;

    public WechatPayAuthServiceImpl(WechatPayProperties properties, WechatPayCrypto crypto, JsonMapper json, Clock clock) {
        this.properties = properties;
        this.crypto = crypto;
        this.json = json;
        this.clock = clock;
    }

    @Override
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

    @Override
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

    @Override
    public ResponseEntity<byte[]> error(ApiException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.code());
        body.put("message", e.getMessage());
        return respond(e.status(), body);
    }

    private static ApiException signError(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SIGN_ERROR", message);
    }
}
