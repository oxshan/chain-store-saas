package com.chainstore.mock.wechatpay.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.mock.wechatpay.TestKeys;
import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** 签名、验签、加密的单元测试。解密用的是官方文档里的写法（AES/GCM/NoPadding，tag 128 位）。 */
class WechatPayCryptoTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final TestKeys PLATFORM = TestKeys.generate("mock platform");
    private static final TestKeys MERCHANT = TestKeys.generate("mock merchant");

    private static WechatPayProperties properties(String platformKey, String platformCert, String merchantCert) {
        return new WechatPayProperties("http://localhost:8091/", "1900000001", API_V3_KEY, platformKey, platformCert, merchantCert,
                null, null, null);
    }

    private final WechatPayCrypto crypto = new WechatPayCrypto(
            properties(PLATFORM.privateKeyPem(), PLATFORM.certificatePem(), MERCHANT.certificatePem()));

    private static String decrypt(String key, String nonce, String associatedData, String ciphertext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8)));
        cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.getDecoder().decode(ciphertext)), StandardCharsets.UTF_8);
    }

    @Test
    void responseSignatureCoversTimestampNonceAndBodyEachEndingWithNewline() {
        byte[] body = "{\"h5_url\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        String signature = crypto.signResponse("1722850421", "nonce-1", body);

        assertThat(PLATFORM.verify("1722850421\nnonce-1\n{\"h5_url\":\"x\"}\n", signature)).isTrue();
        assertThat(PLATFORM.verify("1722850421\nnonce-1\n{\"h5_url\":\"x\"}", signature)).isFalse();
        assertThat(PLATFORM.verify("1722850422\nnonce-1\n{\"h5_url\":\"x\"}\n", signature)).isFalse();
        // 空报文主体（204）：最后一行只有一个换行
        assertThat(PLATFORM.verify("1\nn\n\n", crypto.signResponse("1", "n", new byte[0]))).isTrue();
    }

    @Test
    void requestSignatureIsVerifiedWithTheMerchantCertificate() {
        byte[] body = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String signature = MERCHANT.sign("POST\n/v3/pay/partner/transactions/h5\n1554208460\nnonce\n{\"a\":1}\n");

        assertThat(crypto.verifyRequest("POST", "/v3/pay/partner/transactions/h5", "1554208460", "nonce", body, signature)).isTrue();
        assertThat(crypto.verifyRequest("GET", "/v3/pay/partner/transactions/h5", "1554208460", "nonce", body, signature)).isFalse();
        assertThat(crypto.verifyRequest("POST", "/v3/pay/partner/transactions/h5?x=1", "1554208460", "nonce", body, signature)).isFalse();
        assertThat(crypto.verifyRequest("POST", "/v3/pay/partner/transactions/h5", "1554208460", "nonce",
                "{\"a\":2}".getBytes(StandardCharsets.UTF_8), signature)).isFalse();
        // 用别的私钥签的、不是 Base64 的
        assertThat(crypto.verifyRequest("POST", "/v3/pay/partner/transactions/h5", "1554208460", "nonce", body,
                PLATFORM.sign("POST\n/v3/pay/partner/transactions/h5\n1554208460\nnonce\n{\"a\":1}\n"))).isFalse();
        assertThat(crypto.verifyRequest("POST", "/v3/pay/partner/transactions/h5", "1554208460", "nonce", body, "不是 base64")).isFalse();
    }

    @Test
    void encryptedResourceDecryptsWithTheApiV3KeyNonceAndAssociatedData() throws Exception {
        String plain = "{\"out_trade_no\":\"P1\",\"描述\":\"中文\"}";
        String ciphertext = crypto.encrypt(plain, "abcdefghijkl", "transaction");

        assertThat(decrypt(API_V3_KEY, "abcdefghijkl", "transaction", ciphertext)).isEqualTo(plain);
        // 密钥、随机串、附加数据任何一个不对都解不开
        assertThatThrownBy(() -> decrypt("fedcba9876543210fedcba9876543210", "abcdefghijkl", "transaction", ciphertext))
                .isInstanceOf(AEADBadTagException.class);
        assertThatThrownBy(() -> decrypt(API_V3_KEY, "abcdefghijkm", "transaction", ciphertext)).isInstanceOf(AEADBadTagException.class);
        assertThatThrownBy(() -> decrypt(API_V3_KEY, "abcdefghijkl", "refund", ciphertext)).isInstanceOf(AEADBadTagException.class);
    }

    @Test
    void keysCanBeGivenAsPemOrAsBase64OfThePem() {
        String base64Key = Base64.getEncoder().encodeToString(PLATFORM.privateKeyPem().getBytes(StandardCharsets.UTF_8));
        String base64Cert = Base64.getEncoder().encodeToString(PLATFORM.certificatePem().getBytes(StandardCharsets.UTF_8));
        WechatPayCrypto fromBase64 = new WechatPayCrypto(properties(base64Key, base64Cert, MERCHANT.certificatePem()));

        assertThat(fromBase64.platformSerial()).isEqualTo(PLATFORM.serial()).matches("[0-9A-F]+");
        assertThat(fromBase64.merchantSerial()).isEqualTo(MERCHANT.serial());
        assertThat(PLATFORM.verify("1\nn\nbody\n", fromBase64.signResponse("1", "n", "body".getBytes(StandardCharsets.UTF_8)))).isTrue();
    }

    @Test
    void badConfigurationFailsAtStartup() {
        // 平台私钥和平台证书不是一对
        assertThatThrownBy(() -> new WechatPayCrypto(properties(MERCHANT.privateKeyPem(), PLATFORM.certificatePem(), MERCHANT.certificatePem())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("不是一对");
        assertThatThrownBy(() -> new WechatPayCrypto(properties("garbage!!", PLATFORM.certificatePem(), MERCHANT.certificatePem())))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new WechatPayCrypto(properties(PLATFORM.privateKeyPem(), PLATFORM.privateKeyPem(), MERCHANT.certificatePem())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("证书");
        // 缺配置、APIv3 密钥不是 32 字节
        assertThatThrownBy(() -> new WechatPayProperties("http://x", "1900000001", "short", "k", "c", "c", null, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("api-v3-key");
        assertThatThrownBy(() -> new WechatPayProperties("http://x", "1900000001", API_V3_KEY, " ", "c", "c", null, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("platform-private-key");
        assertThatThrownBy(() -> new WechatPayProperties("http://x", "1900000001", API_V3_KEY, "k", "c", null, null, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant-certificate");
    }

    @Test
    void defaultsFollowTheOfficialRetrySchedule() {
        WechatPayProperties properties = properties("k", "c", "c");

        assertThat(properties.publicUrl()).isEqualTo("http://localhost:8091");
        assertThat(properties.callback().retryIntervals()).hasSize(15)
                .startsWith(java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(30),
                        java.time.Duration.ofMinutes(3), java.time.Duration.ofMinutes(10))
                .endsWith(java.time.Duration.ofHours(6), java.time.Duration.ofHours(6));
        assertThat(properties.callback().timeout()).isEqualTo(java.time.Duration.ofSeconds(5));
        assertThat(properties.timestampTolerance()).isEqualTo(java.time.Duration.ofMinutes(5));
    }
}
