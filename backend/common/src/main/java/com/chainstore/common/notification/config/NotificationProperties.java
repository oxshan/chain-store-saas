package com.chainstore.common.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短信通知配置。
 *
 * @param maxRetries 单条事件最大失败次数（默认 3 次），达到上限后标记 {@code FAILED} 并停止 RocketMQ 重试
 */
@ConfigurationProperties("chainstore.notification")
public record NotificationProperties(int maxRetries) {

    public static final int DEFAULT_MAX_RETRIES = 3;

    public NotificationProperties {
        if (maxRetries <= 0) {
            maxRetries = DEFAULT_MAX_RETRIES;
        }
    }
}
