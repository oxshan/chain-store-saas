package com.chainstore.auth.internal.customer;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短信验证码规则（PRD M7b）。默认值就是需求里定的值，一般不需要配置。
 *
 * @param ttl           验证码有效期，默认 5 分钟
 * @param cooldown      同一手机号两次发送的最小间隔，默认 60 秒
 * @param dailyLimit    同一手机号每天（自然日，Asia/Shanghai）最多发送次数，默认 10
 * @param ipHourlyLimit 同一 IP 每小时最多发送次数，默认 50
 * @param maxAttempts   同一个验证码最多允许输错的次数，达到后验证码作废（防暴力猜测），默认 5
 */
@ConfigurationProperties("chainstore.auth.sms-code")
public record SmsCodeProperties(Duration ttl, Duration cooldown, Integer dailyLimit, Integer ipHourlyLimit, Integer maxAttempts) {

    public SmsCodeProperties {
        ttl = ttl == null ? Duration.ofMinutes(5) : ttl;
        cooldown = cooldown == null ? Duration.ofSeconds(60) : cooldown;
        dailyLimit = dailyLimit == null ? 10 : dailyLimit;
        ipHourlyLimit = ipHourlyLimit == null ? 50 : ipHourlyLimit;
        maxAttempts = maxAttempts == null ? 5 : maxAttempts;
    }
}
