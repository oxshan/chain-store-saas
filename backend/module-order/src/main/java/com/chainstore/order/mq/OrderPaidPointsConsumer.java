package com.chainstore.order.mq;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.service.OrderPaidPointsService;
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
 * 消费订单支付成功事件（主题 {@code order-paid}），按原 PAY 单幂等发放购物赠分。
 *
 * <p>与履约消费组 {@link OrderPaidConsumer#GROUP} 解耦，采用独立消费组 {@link #GROUP}；
 * 主题与消费组已在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 登记。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(
        topic = OrderPaidEvent.TOPIC,
        consumerGroup = OrderPaidPointsConsumer.GROUP,
        tag = "*")
public class OrderPaidPointsConsumer implements RocketMQListener {

    public static final String GROUP = "order-paid-points";

    private final OrderPaidPointsService orderPaidPointsService;
    private final JsonMapper jsonMapper;

    @Override
    public ConsumeResult consume(MessageView message) {
        OrderPaidEvent event;
        try {
            String raw = StandardCharsets.UTF_8.decode(message.getBody()).toString();
            event = jsonMapper.readValue(raw, OrderPaidEvent.class);
        } catch (RuntimeException e) {
            log.error("无法解析的 order-paid（赠分）消息，丢弃: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        if (event == null) {
            log.error("order-paid（赠分）消息内容为空，丢弃: msgId={}", message.getMessageId());
            return ConsumeResult.SUCCESS;
        }
        try {
            orderPaidPointsService.handleOrderPaid(event);
            return ConsumeResult.SUCCESS;
        } catch (BizException e) {
            log.warn("order-paid（赠分）确定性业务拒收，不再重试: merchantId={} payOrderId={} payOrderNo={} code={} msgId={}",
                    event.getMerchantId(), event.getPayOrderId(), event.getPayOrderNo(),
                    e.code(), message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        } catch (RuntimeException e) {
            log.warn("处理 order-paid（赠分）发生瞬态异常，稍后重试: merchantId={} payOrderId={} payOrderNo={} msgId={}",
                    event.getMerchantId(), event.getPayOrderId(), event.getPayOrderNo(),
                    message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
