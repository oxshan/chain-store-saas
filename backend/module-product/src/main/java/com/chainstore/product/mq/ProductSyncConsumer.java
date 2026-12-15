package com.chainstore.product.mq;

import com.chainstore.product.bo.ProductSyncMessageBO;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 消费商品同步消息（主题 product-sync）。主题和消费组在 deploy/docker-compose.yml 的 rocketmq-init 里登记。 */
@Component
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(topic = ProductSyncMessageBO.TOPIC, consumerGroup = ProductSyncConsumer.GROUP, tag = "*")
public class ProductSyncConsumer implements RocketMQListener {

    public static final String GROUP = "product-sync";
    private static final Logger log = LoggerFactory.getLogger(ProductSyncConsumer.class);

    private final ProductSyncMessageHandler handler;

    public ProductSyncConsumer(ProductSyncMessageHandler handler) {
        this.handler = handler;
    }

    @Override
    public ConsumeResult consume(MessageView message) {
        ProductSyncMessageBO body;
        try {
            body = handler.parse(StandardCharsets.UTF_8.decode(message.getBody()).toString());
        } catch (RuntimeException e) {
            log.error("无法解析的商品同步消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        return handler.handle(body, message.getDeliveryAttempt()) ? ConsumeResult.SUCCESS : ConsumeResult.FAILURE;
    }
}
