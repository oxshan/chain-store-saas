package com.chainstore.common.notification.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.notification.service.NotificationService;
import com.chainstore.common.tenant.MerchantContext;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NotificationSmsConsumerTest {

    private final NotificationService service = mock(NotificationService.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final NotificationSmsConsumer consumer = new NotificationSmsConsumer(service, jsonMapper);

    private static MessageView messageWithBody(String body) {
        MessageView view = mock(MessageView.class);
        when(view.getBody()).thenReturn(ByteBuffer.wrap(body.getBytes(StandardCharsets.UTF_8)));
        return view;
    }

    @Test
    void setsMerchantContextWhenMerchantIdPresentAndReturnsSuccess() {
        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("evt-1")
                .merchantId(88L)
                .receiverPhone("13800000001")
                .templateCode("REFUND_SUCCEEDED")
                .params(Map.of("amount", "12.50"))
                .build();
        AtomicReference<Long> seenMerchantId = new AtomicReference<>();
        when(service.handleSmsEvent(any())).thenAnswer(inv -> {
            seenMerchantId.set(MerchantContext.get());
            return true;
        });

        ConsumeResult result = consumer.consume(messageWithBody(jsonMapper.writeValueAsString(event)));

        assertThat(result).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(seenMerchantId.get()).isEqualTo(88L);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void returnsFailureWhenServiceRequestsRetryOrThrows() {
        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("evt-2")
                .receiverPhone("13800000002")
                .templateCode("REFUND_SUCCEEDED")
                .params(Map.of("amount", "5.00"))
                .build();
        String json = jsonMapper.writeValueAsString(event);

        when(service.handleSmsEvent(any())).thenReturn(false);
        assertThat(consumer.consume(messageWithBody(json))).isEqualTo(ConsumeResult.FAILURE);

        when(service.handleSmsEvent(any())).thenThrow(new RuntimeException("db timeout"));
        assertThat(consumer.consume(messageWithBody(json))).isEqualTo(ConsumeResult.FAILURE);
    }

    @Test
    void dropsMalformedJsonWithSuccessToAvoidInfiniteRetry() {
        ConsumeResult result = consumer.consume(messageWithBody("{not-valid-json"));

        assertThat(result).isEqualTo(ConsumeResult.SUCCESS);
        verifyNoInteractions(service);
    }
}
