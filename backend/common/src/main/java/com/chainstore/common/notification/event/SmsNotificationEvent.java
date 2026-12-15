package com.chainstore.common.notification.event;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 短信通知领域事件（MQ 消息体，主题 {@value #TOPIC}）。
 *
 * <p>各业务模块在事务内通过 {@link com.chainstore.common.notification.NotificationPublisher} 发布，
 * 由 {@code NotificationSmsConsumer} 消费并调用 {@code SmsService} 发送短信。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SmsNotificationEvent {

    /** RocketMQ 主题（同步登记在 deploy/docker-compose.yml 的 rocketmq-init）。 */
    public static final String TOPIC = "notification-sms";

    /** RocketMQ 消费组（同步登记在 deploy/docker-compose.yml 的 rocketmq-init）。 */
    public static final String CONSUMER_GROUP = "notification-sms";

    /** 全局唯一事件 ID，同时作为 outbox msg_key 与 sys_notification_log.event_id 的幂等键。 */
    private String eventId;

    /** 商户 ID，平台级通知为空。 */
    private Long merchantId;

    /** 接收人手机号。 */
    private String receiverPhone;

    /** 短信模板码（对应 {@link com.chainstore.common.sms.SmsTemplate#code()}）。 */
    private String templateCode;

    /** 模板参数。 */
    private Map<String, String> params;
}
