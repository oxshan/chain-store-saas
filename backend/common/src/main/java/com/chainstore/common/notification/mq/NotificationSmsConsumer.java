package com.chainstore.common.notification.mq;

import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.notification.service.NotificationService;
import com.chainstore.common.tenant.MerchantContext;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 短信通知消费者：订阅 {@value SmsNotificationEvent#TOPIC}，按消息内 {@code merchantId} 设置商户上下文后交由
 * {@link NotificationService} 幂等发送。
 *
 * <p>主题与消费组登记在 {@code deploy/docker-compose.yml} 的 {@code rocketmq-init} 中；
 * 仅在 {@code chainstore.mq.enabled=true} 时注册 Bean。
 */
@RocketMQMessageListener(
        topic = SmsNotificationEvent.TOPIC,
        consumerGroup = SmsNotificationEvent.CONSUMER_GROUP,
        tag = "*")
public class NotificationSmsConsumer implements RocketMQListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationSmsConsumer.class);

    private final NotificationService notificationService;
    private final JsonMapper jsonMapper;

    public NotificationSmsConsumer(NotificationService notificationService, JsonMapper jsonMapper) {
        this.notificationService = notificationService;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public ConsumeResult consume(MessageView message) {
        String body = StandardCharsets.UTF_8.decode(message.getBody()).toString();
        SmsNotificationEvent event;
        try {
            event = jsonMapper.readValue(body, SmsNotificationEvent.class);
        } catch (JacksonException e) {
            log.error("短信通知消息体不是合法 JSON，丢弃避免死循环: msgId={}", message.getMessageId(), e);
            return ConsumeResult.SUCCESS;
        }
        try {
            boolean done = event.getMerchantId() != null
                    ? MerchantContext.callAs(event.getMerchantId(), () -> notificationService.handleSmsEvent(event))
                    : notificationService.handleSmsEvent(event);
            return done ? ConsumeResult.SUCCESS : ConsumeResult.FAILURE;
        } catch (RuntimeException e) {
            log.warn("处理短信通知事件出现异常，稍后重试: msgId={} eventId={}", message.getMessageId(), event.getEventId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
