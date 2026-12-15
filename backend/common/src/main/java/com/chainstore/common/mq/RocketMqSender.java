package com.chainstore.common.mq;

import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.message.MessageBuilder;
import org.apache.rocketmq.client.core.RocketMQClientTemplate;

/**
 * 用 RocketMQ 5 客户端发送普通消息。Producer 的创建、配置和关闭由
 * {@code rocketmq-v5-client-spring-boot-starter} 管理（{@code rocketmq.producer.*}），这里只负责组装消息。
 */
public class RocketMqSender implements MqSender {

    private final RocketMQClientTemplate template;
    private final ClientServiceProvider provider = ClientServiceProvider.loadService();

    public RocketMqSender(RocketMQClientTemplate template) {
        this.template = template;
    }

    @Override
    public void send(MqMessage message) {
        MessageBuilder builder = provider.newMessageBuilder()
                .setTopic(message.topic())
                .setKeys(message.key())
                .setBody(message.payload().getBytes(StandardCharsets.UTF_8));
        if (message.tag() != null && !message.tag().isBlank()) {
            builder.setTag(message.tag());
        }
        try {
            template.getProducer().send(builder.build());
        } catch (ClientException | RuntimeException e) {
            throw new MqSendException("发送消息失败 topic=" + message.topic() + " key=" + message.key(), e);
        }
    }
}
