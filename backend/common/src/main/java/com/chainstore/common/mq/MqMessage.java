package com.chainstore.common.mq;

import java.util.Objects;

/**
 * 一条要发到消息队列的消息。
 *
 * @param topic   主题
 * @param tag     标签，可为 null
 * @param key     业务唯一键（消费端按它去重），对应 RocketMQ 的 message key
 * @param payload 消息体 JSON
 */
public record MqMessage(String topic, String tag, String key, String payload) {

    public MqMessage {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(payload, "payload");
    }
}
