package com.chainstore.mock.wechatpay.service.impl;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * 微信支付 APIv3 的密码学部分：SHA256-RSA 签名 / 验签、AEAD_AES_256_GCM 加密。
 *
 * <ul>
 *   <li>请求签名串：{@code 方法\nURL\n时间戳\n随机串\n报文主体\n}，由商户私钥签名，这里用商户证书验签；</li>
 *   <li>应答 / 回调签名串：{@code 时间戳\n随机串\n报文主体\n}，由平台私钥签名；</li>
 *   <li>回调的 resource：用 APIv3 密钥做 AES-256-GCM，密文（含 16 字节 tag）再 Base64。</li>
 * </ul>
 */
@Component
public class WechatPayCrypto {

    private static final String NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int GCM_TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final PrivateKey platformPrivateKey;
    private final X509Certificate platformCertificate;
    private final X509Certificate merchantCertificate;
    private final byte[] apiV3Key;

    public WechatPayCrypto(WechatPayProperties properties) {
        this.platformPrivateKey = parsePrivateKey(properties.platformPrivateKey());
        this.platformCertificate = parseCertificate(properties.platformCertificate());
        this.merchantCertificate = parseCertificate(properties.merchantCertificate());
        this.apiV3Key = properties.apiV3Key().getBytes(StandardCharsets.UTF_8);
        // 平台私钥和平台证书必须是一对，否则调用方永远验不过，启动时就报出来
        byte[] probe = "probe".getBytes(StandardCharsets.UTF_8);
        if (!verify(platformCertificate, probe, sign(platformPrivateKey, probe))) {
            throw new IllegalStateException("mock-wechatpay.platform-private-key 与 platform-certificate 不是一对");
        }
    }

    public String platformSerial() {
        return serialOf(platformCertificate);
    }

    public String merchantSerial() {
        return serialOf(merchantCertificate);
    }

    /** 给应答或回调签名，返回 Base64。 */
    public String signResponse(String timestamp, String nonce, byte[] body) {
        return Base64.getEncoder().encodeToString(sign(platformPrivateKey, concat(timestamp + "\n" + nonce + "\n", body)));
    }

    /** 验证请求签名（商户证书）。 */
    public boolean verifyRequest(String method, String url, String timestamp, String nonce, byte[] body, String signature) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return verify(merchantCertificate, concat(method + "\n" + url + "\n" + timestamp + "\n" + nonce + "\n", body), decoded);
    }

    /** AEAD_AES_256_GCM 加密，返回 Base64（密文后面带 16 字节 tag）。 */
    public String encrypt(String plaintext, String nonce, String associatedData) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(apiV3Key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce.getBytes(StandardCharsets.UTF_8)));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String randomNonce(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(NONCE_CHARS.charAt(random.nextInt(NONCE_CHARS.length())));
        }
        return sb.toString();
    }

    public String randomDigits(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('0' + random.nextInt(10)));
        }
        return sb.toString();
    }

    /** 证书序列号：大写十六进制，与微信支付的写法一致。 */
    public static String serialOf(X509Certificate certificate) {
        return certificate.getSerialNumber().toString(16).toUpperCase();
    }

    static byte[] sign(PrivateKey key, byte[] message) {
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(key);
            signer.update(message);
            return signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean verify(X509Certificate certificate, byte[] message, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(certificate);
            verifier.update(message);
            return verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    static PrivateKey parsePrivateKey(String value) {
        String pem = pemText(value);
        if (!pem.contains("-----BEGIN PRIVATE KEY-----")) {
            throw new IllegalStateException("私钥必须是 PKCS#8 PEM（-----BEGIN PRIVATE KEY-----）");
        }
        String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("私钥解析失败", e);
        }
    }

    static X509Certificate parseCertificate(String value) {
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pemText(value).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("证书解析失败", e);
        }
    }

    /** 配置值可以是 PEM 原文，也可以是 PEM 文件内容的 Base64（单行，方便写进 .env）。 */
    static String pemText(String value) {
        String text = value.trim();
        if (text.startsWith("-----BEGIN")) {
            return text;
        }
        try {
            return new String(Base64.getMimeDecoder().decode(text), StandardCharsets.UTF_8).trim();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("密钥 / 证书既不是 PEM 也不是 PEM 的 Base64", e);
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
