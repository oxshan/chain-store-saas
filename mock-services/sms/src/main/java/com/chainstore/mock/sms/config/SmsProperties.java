package com.chainstore.mock.sms.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param appKey             调用方标识
 * @param appSecret          签名密钥，至少 16 字节；没有默认值
 * @param timestampTolerance 请求时间戳允许的偏差，超出视为重放
 * @param templates          模板码 → 内容（占位符 {@code ${参数名}}）
 */
@ConfigurationProperties("mock-sms")
public record SmsProperties(String appKey, String appSecret, Duration timestampTolerance, Map<String, String> templates) {

    private static final int MIN_SECRET_BYTES = 16;

    public SmsProperties {
        if (appKey == null || appKey.isBlank()) {
            throw new IllegalStateException("mock-sms.app-key 未配置");
        }
        if (appSecret == null || appSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("mock-sms.app-secret（环境变量 SMS_MOCK_APP_SECRET）未配置或不足 " + MIN_SECRET_BYTES + " 字节");
        }
        timestampTolerance = timestampTolerance == null ? Duration.ofMinutes(5) : timestampTolerance;
        templates = templates == null ? Map.of() : Map.copyOf(templates);
    }
}
