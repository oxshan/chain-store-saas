package com.chainstore.mock.wechatpay.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param publicUrl           浏览器访问本服务的地址，用来拼收银台地址
 * @param spMchid             服务商商户号
 * @param apiV3Key            APIv3 密钥，32 字节；没有默认值
 * @param platformPrivateKey  平台私钥（PKCS#8 PEM 或其 Base64）；没有默认值
 * @param platformCertificate 平台证书（X.509 PEM 或其 Base64）；没有默认值
 * @param merchantCertificate 商户 API 证书（X.509 PEM 或其 Base64），用来验请求签名；没有默认值
 * @param timestampTolerance  请求时间戳允许的偏差
 * @param callback            回调推送
 * @param refundDelay         申请退款后多久变成退款成功
 */
@ConfigurationProperties("mock-wechatpay")
public record WechatPayProperties(String publicUrl, String spMchid, String apiV3Key, String platformPrivateKey,
        String platformCertificate, String merchantCertificate, Duration timestampTolerance, Callback callback,
        Duration refundDelay) {

    public static final int API_V3_KEY_BYTES = 32;

    /** 微信支付官方的回调重试节奏。 */
    public static final List<Duration> OFFICIAL_RETRY_INTERVALS = List.of(
            Duration.ofSeconds(15), Duration.ofSeconds(15), Duration.ofSeconds(30), Duration.ofMinutes(3),
            Duration.ofMinutes(10), Duration.ofMinutes(20), Duration.ofMinutes(30), Duration.ofMinutes(30),
            Duration.ofMinutes(30), Duration.ofMinutes(60), Duration.ofHours(3), Duration.ofHours(3),
            Duration.ofHours(3), Duration.ofHours(6), Duration.ofHours(6));

    public WechatPayProperties {
        if (isBlank(publicUrl)) {
            throw new IllegalStateException("mock-wechatpay.public-url 未配置");
        }
        publicUrl = publicUrl.trim().replaceAll("/+$", "");
        if (isBlank(spMchid)) {
            throw new IllegalStateException("mock-wechatpay.sp-mchid 未配置");
        }
        spMchid = spMchid.trim();
        if (apiV3Key == null || apiV3Key.getBytes(StandardCharsets.UTF_8).length != API_V3_KEY_BYTES) {
            throw new IllegalStateException("mock-wechatpay.api-v3-key（环境变量 WECHATPAY_API_V3_KEY）未配置或不是 "
                    + API_V3_KEY_BYTES + " 字节");
        }
        requirePem(platformPrivateKey, "platform-private-key", "WECHATPAY_PLATFORM_PRIVATE_KEY");
        requirePem(platformCertificate, "platform-certificate", "WECHATPAY_PLATFORM_CERT");
        requirePem(merchantCertificate, "merchant-certificate", "WECHATPAY_MCH_CERT");
        timestampTolerance = timestampTolerance == null ? Duration.ofMinutes(5) : timestampTolerance;
        callback = callback == null ? new Callback(null, null, null) : callback;
        refundDelay = refundDelay == null ? Duration.ofSeconds(1) : refundDelay;
    }

    /**
     * @param schedulerEnabled 是否启动后台任务（推送回调、完成退款）
     * @param timeout          对方多久不应答算超时
     * @param retryIntervals   首次推送失败后的重试间隔；用完后不再推送
     */
    public record Callback(Boolean schedulerEnabled, Duration timeout, List<Duration> retryIntervals) {

        public Callback {
            schedulerEnabled = schedulerEnabled == null || schedulerEnabled;
            timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
            retryIntervals = retryIntervals == null ? OFFICIAL_RETRY_INTERVALS : List.copyOf(retryIntervals);
        }
    }

    private static void requirePem(String value, String property, String env) {
        if (isBlank(value)) {
            throw new IllegalStateException("mock-wechatpay." + property + "（环境变量 " + env + "）未配置");
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
