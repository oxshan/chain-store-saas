package com.chainstore.common.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NotificationPublisherImplTest {

    private final MqOutbox mqOutbox = mock(MqOutbox.class);
    private final NotificationPublisherImpl publisher = new NotificationPublisherImpl(mqOutbox);

    @AfterEach
    void clearContext() {
        MerchantContext.clear();
    }

    @Test
    void publishWritesImmediateEventWithMerchantContextToOutbox() {
        MerchantContext.set(1001L);
        ArgumentCaptor<SmsNotificationEvent> captor = ArgumentCaptor.forClass(SmsNotificationEvent.class);
        when(mqOutbox.publishAt(eq(SmsNotificationEvent.TOPIC), eq("EXPRESS_SHIPPED"),
                eq("ship:PKG-1"), captor.capture(), isNull())).thenReturn(true);

        boolean published = publisher.publish("ship:PKG-1", "13800000001", SmsTemplate.EXPRESS_SHIPPED,
                Map.of("companyName", "顺丰速运", "waybillNo", "SF001"));

        assertThat(published).isTrue();
        SmsNotificationEvent event = captor.getValue();
        assertThat(event.getEventId()).isEqualTo("ship:PKG-1");
        assertThat(event.getMerchantId()).isEqualTo(1001L);
        assertThat(event.getReceiverPhone()).isEqualTo("13800000001");
        assertThat(event.getTemplateCode()).isEqualTo("EXPRESS_SHIPPED");
        assertThat(event.getParams()).containsEntry("companyName", "顺丰速运").containsEntry("waybillNo", "SF001");
    }

    @Test
    void publishAtPassesDeliverAtAndAllowsNullMerchantId() {
        LocalDateTime deliverAt = LocalDateTime.of(2026, 12, 16, 13, 0, 0);
        ArgumentCaptor<SmsNotificationEvent> captor = ArgumentCaptor.forClass(SmsNotificationEvent.class);
        when(mqOutbox.publishAt(eq(SmsNotificationEvent.TOPIC), eq("PICKUP_REMINDER"),
                eq("remind:ORD-1"), captor.capture(), eq(deliverAt))).thenReturn(true);

        boolean published = publisher.publishAt("remind:ORD-1", "13800000002", SmsTemplate.PICKUP_REMINDER,
                Map.of("storeName", "测试店", "pickupTime", "14:00", "pickupCode", "123456"), deliverAt);

        assertThat(published).isTrue();
        assertThat(captor.getValue().getMerchantId()).isNull();
        verify(mqOutbox).publishAt(eq(SmsNotificationEvent.TOPIC), eq("PICKUP_REMINDER"),
                eq("remind:ORD-1"), captor.capture(), eq(deliverAt));
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> publisher.publish(" ", "13800000001", SmsTemplate.REFUND_SUCCEEDED, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish("a".repeat(65), "13800000001", SmsTemplate.REFUND_SUCCEEDED, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish("evt-1", " ", SmsTemplate.REFUND_SUCCEEDED, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish("evt-1", "13800000001", null, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
