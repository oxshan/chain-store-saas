package com.chainstore.order.mq;

import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.service.OrderPaidFulfillmentService;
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
 * 消费订单支付成功事件（主题 {@code order-paid}），触发自提核销码生成与短信通知登记。
 *
 * <p>主题与消费组已在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 登记。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(topic = OrderPaidEvent.TOPIC, consumerGroup = OrderPaidConsumer.GROUP, tag = "*")
public class OrderPaidConsumer implements RocketMQListener {

    public static final String GROUP = "order-paid-pickup";

    private final OrderPaidFulfillmentService orderPaidFulfillmentService;
    private final JsonMapper jsonMapper;

    @Override
    public ConsumeResult consume(MessageView message) {
        OrderPaidEvent event;
        try {
            String raw = StandardCharsets.UTF_8.decode(message.getBody()).toString();
            event = jsonMapper.readValue(raw, OrderPaidEvent.class);
        } catch (RuntimeException e) {
            log.error("无法解析的 order-paid 消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        try {
            orderPaidFulfillmentService.handleOrderPaid(event);
            return ConsumeResult.SUCCESS;
        } catch (RuntimeException e) {
            log.warn("处理 order-paid 失败，稍后重试: payOrderId={} msgId={}",
                    event == null ? null : event.getPayOrderId(), message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
