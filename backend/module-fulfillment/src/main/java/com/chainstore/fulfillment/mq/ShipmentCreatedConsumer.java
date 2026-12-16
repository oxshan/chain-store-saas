package com.chainstore.fulfillment.mq;

import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.service.ShipmentTrackSubscribeService;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 消费包裹创建事件（主题 {@code shipment-created}），向物流服务订阅运单。
 *
 * <p>主题与消费组已在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 登记。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(topic = ShipmentCreatedEvent.TOPIC, consumerGroup = ShipmentCreatedConsumer.GROUP, tag = "*")
public class ShipmentCreatedConsumer implements RocketMQListener {

    public static final String GROUP = "shipment-created-track";

    private final ShipmentTrackSubscribeService subscribeService;
    private final JsonMapper jsonMapper;

    @Override
    public ConsumeResult consume(MessageView message) {
        ShipmentCreatedEvent event;
        try {
            String raw = StandardCharsets.UTF_8.decode(message.getBody()).toString();
            event = jsonMapper.readValue(raw, ShipmentCreatedEvent.class);
        } catch (RuntimeException e) {
            log.error("无法解析的 shipment-created 消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        try {
            subscribeService.handleShipmentCreated(event);
            return ConsumeResult.SUCCESS;
        } catch (LogisticsTrackException e) {
            log.warn("物流轨迹订阅失败，稍后重试: shipmentId={} msgId={} err={}",
                    event == null ? null : event.getShipmentId(), message.getMessageId(), e.getMessage());
            return ConsumeResult.FAILURE;
        } catch (RuntimeException e) {
            log.warn("处理 shipment-created 失败，稍后重试: shipmentId={} msgId={}",
                    event == null ? null : event.getShipmentId(), message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
