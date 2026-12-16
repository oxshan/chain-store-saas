package com.chainstore.payment.internal.wechat;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 微信支付（服务商模式）配置。密钥和证书都没有默认值，从环境变量读取。
 *
 * <p>密钥和证书可以给 PEM 原文，也可以给 PEM 文件内容的 Base64（单行，方便写进 {@code .env}）。
 *
 * @param baseUrl             接口地址：模拟服务 {@code http://localhost:8091}，真实微信 {@code https://api.mch.weixin.qq.com}
 * @param spMchid             服务商商户号
 * @param spAppid             服务商 APPID（下单必填，需与服务商商户号绑定）
 * @param apiV3Key            APIv3 密钥，32 字节，解密回调报文
 * @param merchantPrivateKey  商户 API 私钥（PKCS#8），给请求签名
 * @param merchantCertificate 商户 API 证书，取它的序列号放进请求的 {@code Authorization}
 * @param platformCertificate 微信支付平台证书，验证应答和回调的签名
 * @param timeout             连接与读取超时，默认 10 秒
 * @param timestampTolerance  应答 / 回调时间戳允许的偏差，默认 5 分钟（官方建议值），超出视为重放
 * @param notifyUrl           微信支付 / 退款异步回调地址，默认 {@value #DEFAULT_NOTIFY_URL}
 * @param mockSubMerchant     是否启用微信支付模拟服务的子商户号分配与补登记，默认 {@code true}
 */
@ConfigurationProperties("chainstore.payment.wechat")
public record WechatPayProperties(String baseUrl, String spMchid, String spAppid, String apiV3Key, String merchantPrivateKey,
        String merchantCertificate, String platformCertificate, Duration timeout, Duration timestampTolerance,
        String notifyUrl, @DefaultValue("true") boolean mockSubMerchant) {

    public static final String DEFAULT_NOTIFY_URL = "http://localhost:8080/api/callback/v1/payments/wechat";

    @ConstructorBinding
    public WechatPayProperties {
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
        timestampTolerance = timestampTolerance == null ? Duration.ofMinutes(5) : timestampTolerance;
        notifyUrl = notifyUrl == null || notifyUrl.isBlank() ? DEFAULT_NOTIFY_URL : notifyUrl;
    }

    /** 向后兼容的 9 参数构造器：默认回调地址与开启模拟子商户号模式。 */
    public WechatPayProperties(String baseUrl, String spMchid, String spAppid, String apiV3Key, String merchantPrivateKey,
            String merchantCertificate, String platformCertificate, Duration timeout, Duration timestampTolerance) {
        this(baseUrl, spMchid, spAppid, apiV3Key, merchantPrivateKey, merchantCertificate, platformCertificate,
                timeout, timestampTolerance, DEFAULT_NOTIFY_URL, true);
    }

    /** 不把密钥带进日志和异常信息。 */
    @Override
    public String toString() {
        return "WechatPayProperties[baseUrl=" + baseUrl + ", spMchid=" + spMchid + ", spAppid=" + spAppid
                + ", notifyUrl=" + notifyUrl + ", mockSubMerchant=" + mockSubMerchant + "]";
    }
}
