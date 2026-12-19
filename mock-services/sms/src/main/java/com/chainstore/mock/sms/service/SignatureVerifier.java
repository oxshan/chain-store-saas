package com.chainstore.mock.sms.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 请求签名校验（AppKey + HMAC-SHA256）。
 *
 * <p>调用方带四个请求头：{@code X-App-Key}、{@code X-Timestamp}（毫秒时间戳）、{@code X-Nonce}（随机串）、
 * {@code X-Signature} = hex(HMAC-SHA256(appSecret, appKey + "\n" + timestamp + "\n" + nonce + "\n" + 请求体原文))。
 */
public interface SignatureVerifier {

    String HEADER_APP_KEY = "X-App-Key";
    String HEADER_TIMESTAMP = "X-Timestamp";
    String HEADER_NONCE = "X-Nonce";
    String HEADER_SIGNATURE = "X-Signature";

    /** @return null 表示通过；否则是失败原因 */
    String verify(String appKey, String timestamp, String nonce, String signature, byte[] body);

    static String sign(String secret, String appKey, String timestamp, String nonce, byte[] body) {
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
