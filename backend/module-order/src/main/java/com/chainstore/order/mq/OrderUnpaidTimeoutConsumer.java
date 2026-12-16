package com.chainstore.order.mq;

import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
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
 * 消费未支付订单超时延时消息（主题 {@code order-unpaid-timeout}），触发未支付自动取消。
 *
 * <p>主题与消费组已在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 登记。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(
        topic = OrderUnpaidTimeoutEvent.TOPIC,
        consumerGroup = OrderUnpaidTimeoutConsumer.GROUP,
        tag = "*")
public class OrderUnpaidTimeoutConsumer implements RocketMQListener {

    public static final String GROUP = "order-unpaid-timeout-cancel";

    private final OrderUnpaidTimeoutService orderUnpaidTimeoutService;
    private final JsonMapper jsonMapper;

    @Override
    public ConsumeResult consume(MessageView message) {
        OrderUnpaidTimeoutEvent event;
        try {
            String raw = StandardCharsets.UTF_8.decode(message.getBody()).toString();
            event = jsonMapper.readValue(raw, OrderUnpaidTimeoutEvent.class);
        } catch (RuntimeException e) {
            log.error("无法解析的 order-unpaid-timeout 消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        if (event == null || event.getMerchantId() == null || event.getPayOrderId() == null) {
            log.error("order-unpaid-timeout 消息缺少必要字段，丢弃: msgId={} event={}",
                    message.getMessageId(), event);
            return ConsumeResult.SUCCESS;
        }
        try {
            TimeoutCancelOutcome outcome = orderUnpaidTimeoutService.handleUnpaidTimeout(
                    event.getMerchantId(), event.getPayOrderId());
            if (outcome == TimeoutCancelOutcome.CANCELED || outcome == TimeoutCancelOutcome.ALREADY_TERMINAL) {
                return ConsumeResult.SUCCESS;
            }
            log.warn("order-unpaid-timeout 暂未完成取消，等待重试: merchantId={} payOrderId={} outcome={} msgId={}",
                    event.getMerchantId(), event.getPayOrderId(), outcome, message.getMessageId());
            return ConsumeResult.FAILURE;
        } catch (RuntimeException e) {
            log.warn("处理 order-unpaid-timeout 失败，稍后重试: merchantId={} payOrderId={} msgId={}",
                    event.getMerchantId(), event.getPayOrderId(), message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
