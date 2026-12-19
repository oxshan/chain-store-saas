package com.chainstore.mock.logistics.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param customer         调用方的 customer（实时查询的授权信息，参与签名）；没有默认值
 * @param key              调用方的授权 key（实时查询参与签名，订阅时放在 param 里）；没有默认值
 * @param autoAdvance      新运单是否自动推进，默认 true
 * @param advanceInterval  自动推进每一步的间隔，默认 1 分钟
 * @param pushRetryDelays  推送失败后的重试间隔；全部用完仍失败就放弃这次推送。默认 30 分钟、30 分钟（快递 100：连续 3 次失败放弃）
 * @param pushTimeout      推送请求的超时，默认 5 秒
 * @param tick             定时任务扫描间隔，默认 1 秒
 * @param schedulerEnabled 是否启动定时任务，默认 true
 */
@ConfigurationProperties("mock-logistics")
public record LogisticsProperties(String customer, String key, Boolean autoAdvance, Duration advanceInterval,
        List<Duration> pushRetryDelays, Duration pushTimeout, Duration tick, Boolean schedulerEnabled) {

    public LogisticsProperties {
        if (customer == null || customer.isBlank()) {
            throw new IllegalStateException("mock-logistics.customer（环境变量 KUAIDI100_CUSTOMER）未配置");
        }
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("mock-logistics.key（环境变量 KUAIDI100_KEY）未配置");
        }
        customer = customer.trim();
        key = key.trim();
        autoAdvance = autoAdvance == null || autoAdvance;
        advanceInterval = positive(advanceInterval, Duration.ofMinutes(1), "advance-interval");
        pushRetryDelays = pushRetryDelays == null ? List.of(Duration.ofMinutes(30), Duration.ofMinutes(30)) : List.copyOf(pushRetryDelays);
        for (Duration delay : pushRetryDelays) {
            positive(delay, null, "push-retry-delays");
        }
        pushTimeout = positive(pushTimeout, Duration.ofSeconds(5), "push-timeout");
        tick = positive(tick, Duration.ofSeconds(1), "tick");
        schedulerEnabled = schedulerEnabled == null || schedulerEnabled;
    }

    private static Duration positive(Duration value, Duration fallback, String name) {
        Duration result = value == null ? fallback : value;
        if (result == null || result.isZero() || result.isNegative()) {
            throw new IllegalStateException("mock-logistics." + name + " 必须大于 0");
        }
        return result;
    }
}
