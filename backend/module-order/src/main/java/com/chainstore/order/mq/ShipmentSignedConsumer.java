package com.chainstore.order.mq;

import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.order.service.OrderShipmentSignedService;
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
 * 消费包裹首次签收事件（主题 {@code shipment-signed}），缩短快递订单自动确认收货倒计时。
 *
 * <p>主题与消费组已在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 登记。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(
        topic = ShipmentSignedEvent.TOPIC,
        consumerGroup = ShipmentSignedConsumer.GROUP,
        tag = "*")
public class ShipmentSignedConsumer implements RocketMQListener {

    public static final String GROUP = "order-shipment-signed-confirm";

    private final OrderShipmentSignedService orderShipmentSignedService;
    private final JsonMapper jsonMapper;

    @Override
    public ConsumeResult consume(MessageView message) {
        ShipmentSignedEvent event;
        try {
            String raw = StandardCharsets.UTF_8.decode(message.getBody()).toString();
            event = jsonMapper.readValue(raw, ShipmentSignedEvent.class);
        } catch (RuntimeException e) {
            log.error("无法解析的 shipment-signed 消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        if (event == null || event.getMerchantId() == null || event.getShopOrderId() == null) {
            log.error("shipment-signed 消息缺少必要字段，丢弃: msgId={} event={}",
                    message.getMessageId(), event);
            return ConsumeResult.SUCCESS;
        }
        try {
            orderShipmentSignedService.handleShipmentSigned(event);
            return ConsumeResult.SUCCESS;
        } catch (RuntimeException e) {
            log.warn("处理 shipment-signed 失败，稍后重试: merchantId={} shopOrderId={} shipmentId={} msgId={}",
                    event.getMerchantId(), event.getShopOrderId(), event.getShipmentId(),
                    message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
