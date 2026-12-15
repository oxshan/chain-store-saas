package com.chainstore.mock.sms;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * 请求签名校验（AppKey + HMAC-SHA256）。
 *
 * <p>调用方带四个请求头：{@code X-App-Key}、{@code X-Timestamp}（毫秒时间戳）、{@code X-Nonce}（随机串）、
 * {@code X-Signature} = hex(HMAC-SHA256(appSecret, appKey + "\n" + timestamp + "\n" + nonce + "\n" + 请求体原文))。
 */
@Component
public class SignatureVerifier {

    public static final String HEADER_APP_KEY = "X-App-Key";
    public static final String HEADER_TIMESTAMP = "X-Timestamp";
    public static final String HEADER_NONCE = "X-Nonce";
    public static final String HEADER_SIGNATURE = "X-Signature";

    private final SmsProperties properties;
    private final Clock clock;

    public SignatureVerifier(SmsProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** @return null 表示通过；否则是失败原因 */
    public String verify(String appKey, String timestamp, String nonce, String signature, byte[] body) {
        if (appKey == null || timestamp == null || nonce == null || signature == null) {
            return "缺少签名请求头";
        }
        if (!MessageDigest.isEqual(appKey.getBytes(StandardCharsets.UTF_8), properties.appKey().getBytes(StandardCharsets.UTF_8))) {
            return "AppKey 不存在";
        }
        long millis;
        try {
            millis = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return "时间戳格式不正确";
        }
        Duration skew = Duration.between(Instant.ofEpochMilli(millis), clock.instant()).abs();
        if (skew.compareTo(properties.timestampTolerance()) > 0) {
            return "时间戳已过期";
        }
        if (nonce.isBlank() || nonce.length() > 64) {
            return "Nonce 不正确";
        }
        String expected = sign(properties.appSecret(), appKey, timestamp, nonce, body);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            return "签名不正确";
        }
        return null;
    }

    public static String sign(String secret, String appKey, String timestamp, String nonce, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((appKey + "\n" + timestamp + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
            mac.update(body);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
