package com.chainstore.common.notification.service.impl;

import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import java.time.LocalDateTime;
import java.util.Map;

/** 通过本地消息表（{@link MqOutbox}）发布短信通知事件。 */
public class NotificationPublisherImpl implements NotificationPublisher {

    private static final int MAX_EVENT_ID_LENGTH = 64;

    private final MqOutbox mqOutbox;

    public NotificationPublisherImpl(MqOutbox mqOutbox) {
        this.mqOutbox = mqOutbox;
    }

    @Override
    public boolean publish(String eventId, String receiverPhone, SmsTemplate template, Map<String, String> params) {
        return publishAt(eventId, receiverPhone, template, params, null);
    }

    @Override
    public boolean publishAt(String eventId, String receiverPhone, SmsTemplate template, Map<String, String> params,
            LocalDateTime deliverAt) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId 不能为空");
        }
        if (eventId.length() > MAX_EVENT_ID_LENGTH) {
            throw new IllegalArgumentException("eventId 长度不能超过 " + MAX_EVENT_ID_LENGTH);
        }
        if (receiverPhone == null || receiverPhone.isBlank()) {
            throw new IllegalArgumentException("receiverPhone 不能为空");
        }
        if (template == null) {
            throw new IllegalArgumentException("template 不能为空");
        }

        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId(eventId.trim())
                .merchantId(MerchantContext.get())
                .receiverPhone(receiverPhone.trim())
                .templateCode(template.code())
                .params(params == null ? Map.of() : Map.copyOf(params))
                .build();

        return mqOutbox.publishAt(SmsNotificationEvent.TOPIC, template.code(), event.getEventId(), event, deliverAt);
    }
}
