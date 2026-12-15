package com.chainstore.common.mq;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 本地消息表投递器配置。
 *
 * @param enabled      是否启动定时投递（需要有可用的 {@link MqSender}）
 * @param pollInterval 扫描间隔，也是延时消息的投递精度
 * @param batchSize    每次扫描最多投递多少条
 * @param maxRetries   投递失败的最大重试次数，超过后标记为 FAILED，需要人工处理
 */
@ConfigurationProperties("chainstore.outbox")
public record OutboxProperties(Boolean enabled, Duration pollInterval, Integer batchSize, Integer maxRetries) {

    public OutboxProperties {
        enabled = enabled == null || enabled;
        pollInterval = pollInterval == null ? Duration.ofSeconds(1) : pollInterval;
        batchSize = batchSize == null ? 100 : batchSize;
        maxRetries = maxRetries == null ? 12 : maxRetries;
    }
}
