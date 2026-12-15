package com.chainstore.common.sms;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短信配置。
 *
 * @param provider 使用哪个通道；目前只有 {@code mock}
 * @param mock     短信模拟服务的地址与凭证
 */
@ConfigurationProperties("chainstore.sms")
public record SmsProperties(String provider, Mock mock) {

    public SmsProperties {
        provider = provider == null || provider.isBlank() ? "mock" : provider.trim().toLowerCase();
    }

    /**
     * @param baseUrl   模拟服务地址，例如 {@code http://localhost:8092}
     * @param appKey    调用方标识
     * @param appSecret 签名密钥（HMAC-SHA256）；没有默认值
     * @param timeout   连接与读取超时
     */
    public record Mock(String baseUrl, String appKey, String appSecret, Duration timeout) {

        public Mock {
            timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
        }
    }
}
