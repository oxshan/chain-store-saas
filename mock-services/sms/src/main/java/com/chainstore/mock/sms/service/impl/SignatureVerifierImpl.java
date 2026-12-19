package com.chainstore.mock.sms.service.impl;

import com.chainstore.mock.sms.config.SmsProperties;
import com.chainstore.mock.sms.service.SignatureVerifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** {@link SignatureVerifier} 实现。 */
@Service
public class SignatureVerifierImpl implements SignatureVerifier {

    private final SmsProperties properties;
    private final Clock clock;

    public SignatureVerifierImpl(SmsProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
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
        String expected = SignatureVerifier.sign(properties.appSecret(), appKey, timestamp, nonce, body);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            return "签名不正确";
        }
        return null;
    }
}
