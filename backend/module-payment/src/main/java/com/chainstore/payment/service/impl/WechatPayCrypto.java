package com.chainstore.payment.service.impl;

import com.chainstore.payment.config.WechatPayProperties;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 微信支付 APIv3 的密码学部分。
 *
 * <ul>
 *   <li>请求签名：签名串 {@code 方法\nURL\n时间戳\n随机串\n报文主体\n}，商户私钥 SHA256-RSA 签名后 Base64；</li>
 *   <li>应答 / 回调验签：签名串 {@code 时间戳\n随机串\n报文主体\n}，用平台证书验；</li>
 *   <li>回调报文解密：AEAD_AES_256_GCM，密钥是 APIv3 密钥，密文 Base64 解码后末尾 16 字节是认证标签。</li>
 * </ul>
 */
final class WechatPayCrypto {

    static final int API_V3_KEY_BYTES = 32;
    private static final int GCM_TAG_BITS = 128;

    private final PrivateKey merchantPrivateKey;
    private final String merchantSerial;
    private final X509Certificate platformCertificate;
    private final String platformSerial;
    private final byte[] apiV3Key;

    WechatPayCrypto(WechatPayProperties properties) {
        require(properties.apiV3Key(), "api-v3-key", "WECHATPAY_API_V3_KEY");
        require(properties.merchantPrivateKey(), "merchant-private-key", "WECHATPAY_MCH_PRIVATE_KEY");
        require(properties.merchantCertificate(), "merchant-certificate", "WECHATPAY_MCH_CERT");
        require(properties.platformCertificate(), "platform-certificate", "WECHATPAY_PLATFORM_CERT");
        this.apiV3Key = properties.apiV3Key().getBytes(StandardCharsets.UTF_8);
        if (apiV3Key.length != API_V3_KEY_BYTES) {
            throw new IllegalStateException("chainstore.payment.wechat.api-v3-key（环境变量 WECHATPAY_API_V3_KEY）必须是 "
                    + API_V3_KEY_BYTES + " 字节");
        }
        this.merchantPrivateKey = parsePrivateKey(properties.merchantPrivateKey());
        X509Certificate merchantCertificate = parseCertificate(properties.merchantCertificate(), "merchant-certificate");
        this.merchantSerial = serialOf(merchantCertificate);
        this.platformCertificate = parseCertificate(properties.platformCertificate(), "platform-certificate");
        this.platformSerial = serialOf(platformCertificate);
        // 商户私钥和商户证书必须是一对，否则每个请求都会被渠道以"签名错误"拒绝；启动时就报出来
        byte[] probe = "probe".getBytes(StandardCharsets.UTF_8);
        if (!verify(merchantCertificate, probe, sign(probe))) {
            throw new IllegalStateException("chainstore.payment.wechat.merchant-private-key 与 merchant-certificate 不是一对");
        }
    }

    /** 商户 API 证书序列号（大写十六进制），放进请求的 Authorization。 */
    String merchantSerial() {
        return merchantSerial;
    }

    /** 平台证书序列号：应答 / 回调的 {@code Wechatpay-Serial} 应该等于它。 */
    String platformSerial() {
        return platformSerial;
    }

    /** 给请求签名，返回 Base64。{@code url} 是去掉域名的绝对路径（含 query）。 */
    String signRequest(String method, String url, String timestamp, String nonce, byte[] body) {
        return Base64.getEncoder().encodeToString(
                sign(concat(method + "\n" + url + "\n" + timestamp + "\n" + nonce + "\n", body)));
    }

    /** 用平台证书验证应答或回调的签名。签名不是合法的 Base64（例如签名探测流量）也返回 false。 */
    boolean verifyPlatformSignature(String timestamp, String nonce, byte[] body, String signature) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return verify(platformCertificate, concat(timestamp + "\n" + nonce + "\n", body), decoded);
    }

    /**
     * 解密回调报文里的 resource。
     *
     * @throws GeneralSecurityException 密文、随机串、附加数据被改过，或 APIv3 密钥不对
     */
    String decrypt(String ciphertext, String nonce, String associatedData) throws GeneralSecurityException {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(ciphertext);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("密文不是合法的 Base64", e);
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(apiV3Key, "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, nonce.getBytes(StandardCharsets.UTF_8)));
        if (associatedData != null && !associatedData.isEmpty()) {
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        }
        return new String(cipher.doFinal(decoded), StandardCharsets.UTF_8);
    }

    private byte[] sign(byte[] message) {
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(merchantPrivateKey);
            signer.update(message);
            return signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("微信支付请求签名失败", e);
        }
    }

    private static boolean verify(X509Certificate certificate, byte[] message, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(certificate);
            verifier.update(message);
            return verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static String serialOf(X509Certificate certificate) {
        return certificate.getSerialNumber().toString(16).toUpperCase();
    }

    private static PrivateKey parsePrivateKey(String value) {
        String pem = pemText(value, "merchant-private-key");
        if (!pem.contains("-----BEGIN PRIVATE KEY-----")) {
            throw new IllegalStateException("chainstore.payment.wechat.merchant-private-key 必须是 PKCS#8 PEM（-----BEGIN PRIVATE KEY-----）");
        }
        String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // 不带原始异常信息：里面可能有密钥片段
            throw new IllegalStateException("chainstore.payment.wechat.merchant-private-key 解析失败");
        }
    }

    private static X509Certificate parseCertificate(String value, String property) {
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pemText(value, property).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("chainstore.payment.wechat." + property + " 不是合法的 X.509 证书", e);
        }
    }

    /** 配置值可以是 PEM 原文，也可以是 PEM 文件内容的 Base64。 */
    private static String pemText(String value, String property) {
        String text = value.trim();
        if (text.startsWith("-----BEGIN")) {
            return text;
        }
        try {
            return new String(Base64.getMimeDecoder().decode(text), StandardCharsets.UTF_8).trim();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("chainstore.payment.wechat." + property + " 既不是 PEM 也不是 PEM 的 Base64");
        }
    }

    private static void require(String value, String property, String env) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("chainstore.payment.wechat." + property + "（环境变量 " + env + "）未配置");
        }
    }

    private static byte[] concat(String prefix, byte[] body) {
        byte[] head = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[head.length + body.length + 1];
        System.arraycopy(head, 0, result, 0, head.length);
        System.arraycopy(body, 0, result, head.length, body.length);
        result[result.length - 1] = '\n';
        return result;
    }
}
