package com.chainstore.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 定时查单补偿任务配置（防微信支付回调丢包）。
 *
 * @param enabled       是否开启定时查单补偿任务，默认 true（测试环境可设 false 由测试显式触发）
 * @param minAgeSeconds 仅扫描创建超过该秒数仍处于 CREATED 的支付单，默认 30 秒
 * @param batchSize     每次扫描的最大条数，默认 50
 * @param intervalMs    定时轮询间隔（毫秒），默认 30000
 */
@ConfigurationProperties("chainstore.payment.reconcile")
public record PaymentReconcileProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("30") int minAgeSeconds,
        @DefaultValue("50") int batchSize,
        @DefaultValue("30000") long intervalMs) {

    public PaymentReconcileProperties {
        minAgeSeconds = Math.max(1, minAgeSeconds);
        batchSize = Math.max(1, Math.min(batchSize, 500));
        intervalMs = Math.max(1000L, intervalMs);
    }
}
