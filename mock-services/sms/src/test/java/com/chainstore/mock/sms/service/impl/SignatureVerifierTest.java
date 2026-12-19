package com.chainstore.mock.sms.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.mock.sms.config.SmsProperties;
import com.chainstore.mock.sms.service.SignatureVerifier;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SignatureVerifierTest {

    private static final String SECRET = "unit-secret-0123456789";
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
    private static final byte[] BODY = "{\"phone\":\"13800000000\"}".getBytes(StandardCharsets.UTF_8);

    private final SignatureVerifier verifier = new SignatureVerifierImpl(
            new SmsProperties("app", SECRET, Duration.ofMinutes(5), Map.of()), Clock.fixed(NOW, ZoneOffset.UTC));

    private String verifyAt(Instant timestamp) {
        String ts = Long.toString(timestamp.toEpochMilli());
        return verifier.verify("app", ts, "nonce", SignatureVerifier.sign(SECRET, "app", ts, "nonce", BODY), BODY);
    }

    @Test
    void signatureIsHmacSha256OverKeyTimestampNonceAndBody() {
        // 用独立工具算出的已知值，防止算法被无意改动：
        // printf 'app\n1\nn\nbody' | openssl dgst -sha256 -hmac 'k'
        assertThat(SignatureVerifier.sign("k", "app", "1", "n", "body".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("5744a23d8746cbc1910a637819f3831ccce11f51d4d35e95d0cac8f01868354d");
    }

    @Test
    void acceptsTimestampsWithinToleranceOnBothSides() {
        assertThat(verifyAt(NOW)).isNull();
        assertThat(verifyAt(NOW.minus(Duration.ofMinutes(5)))).isNull();
        assertThat(verifyAt(NOW.plus(Duration.ofMinutes(5)))).isNull();
        assertThat(verifyAt(NOW.minus(Duration.ofMinutes(5)).minusMillis(1))).isEqualTo("时间戳已过期");
        assertThat(verifyAt(NOW.plus(Duration.ofMinutes(5)).plusMillis(1))).isEqualTo("时间戳已过期");
    }

    @Test
    void uppercaseHexSignatureIsAccepted() {
        String ts = Long.toString(NOW.toEpochMilli());
        String signature = SignatureVerifier.sign(SECRET, "app", ts, "nonce", BODY).toUpperCase();
        assertThat(verifier.verify("app", ts, "nonce", signature, BODY)).isNull();
    }

    @Test
    void anyChangedPartInvalidatesTheSignature() {
        String ts = Long.toString(NOW.toEpochMilli());
        String signature = SignatureVerifier.sign(SECRET, "app", ts, "nonce", BODY);

        assertThat(verifier.verify("app", ts, "other", signature, BODY)).isEqualTo("签名不正确");
        assertThat(verifier.verify("app", Long.toString(NOW.toEpochMilli() + 1), "nonce", signature, BODY)).isEqualTo("签名不正确");
        assertThat(verifier.verify("app", ts, "nonce", signature, "{}".getBytes(StandardCharsets.UTF_8))).isEqualTo("签名不正确");
        assertThat(verifier.verify("other", ts, "nonce", signature, BODY)).isEqualTo("AppKey 不存在");
        assertThat(verifier.verify("app", "abc", "nonce", signature, BODY)).isEqualTo("时间戳格式不正确");
        assertThat(verifier.verify("app", ts, null, signature, BODY)).isEqualTo("缺少签名请求头");
        assertThat(verifier.verify("app", ts, " ", signature, BODY)).isEqualTo("Nonce 不正确");
    }

    @Test
    void secretMustBeConfiguredAndLongEnough() {
        assertThatThrownBy(() -> new SmsProperties("app", null, null, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SmsProperties("app", "short", null, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SmsProperties(" ", SECRET, null, null)).isInstanceOf(IllegalStateException.class);
        assertThat(new SmsProperties("app", SECRET, null, null).timestampTolerance()).isEqualTo(Duration.ofMinutes(5));
    }
}
