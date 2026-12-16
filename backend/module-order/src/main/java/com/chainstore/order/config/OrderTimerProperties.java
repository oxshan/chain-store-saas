package com.chainstore.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 订单定时兜底扫描任务配置。
 *
 * @param enabled      是否开启后台定时兜底扫描，默认 true（测试环境设 false 由集成测试显式触发）
 * @param batchSize    每次扫描的最大条数，默认 100
 * @param fixedDelayMs 定时轮询间隔（毫秒），默认 60000
 */
@ConfigurationProperties("chainstore.order.timer")
public record OrderTimerProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("100") int batchSize,
        @DefaultValue("60000") long fixedDelayMs) {

    public OrderTimerProperties {
        batchSize = Math.max(1, Math.min(batchSize, 500));
        fixedDelayMs = Math.max(1000L, fixedDelayMs);
    }
}
