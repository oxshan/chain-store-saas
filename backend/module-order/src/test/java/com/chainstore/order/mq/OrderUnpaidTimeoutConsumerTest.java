package com.chainstore.order.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageId;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OrderUnpaidTimeoutConsumerTest {

    private OrderUnpaidTimeoutService unpaidTimeoutService;
    private JsonMapper jsonMapper;
    private OrderUnpaidTimeoutConsumer consumer;

    @BeforeEach
    void setUp() {
        unpaidTimeoutService = mock(OrderUnpaidTimeoutService.class);
        jsonMapper = JsonMapper.builder().build();
        consumer = new OrderUnpaidTimeoutConsumer(unpaidTimeoutService, jsonMapper);
    }

    @Test
    void returnsSuccessWhenCanceledOrAlreadyTerminal() {
        OrderUnpaidTimeoutEvent event = new OrderUnpaidTimeoutEvent(
                1001L, 2001L, "202612170001", LocalDateTime.of(2026, 12, 17, 10, 0));
        when(unpaidTimeoutService.handleUnpaidTimeout(1001L, 2001L))
                .thenReturn(TimeoutCancelOutcome.CANCELED)
                .thenReturn(TimeoutCancelOutcome.ALREADY_TERMINAL);

        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(event))))
                .isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(event))))
                .isEqualTo(ConsumeResult.SUCCESS);
    }

    @Test
    void returnsFailureWhenNotYetExpiredOrConflictOrException() {
        OrderUnpaidTimeoutEvent event = new OrderUnpaidTimeoutEvent(
                1001L, 2002L, "202612170002", LocalDateTime.of(2026, 12, 17, 10, 0));
        when(unpaidTimeoutService.handleUnpaidTimeout(1001L, 2002L))
                .thenReturn(TimeoutCancelOutcome.NOT_YET_EXPIRED)
                .thenReturn(TimeoutCancelOutcome.CONFLICT_RETRY)
                .thenThrow(new IllegalStateException("db timeout"));

        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(event))))
                .isEqualTo(ConsumeResult.FAILURE);
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(event))))
                .isEqualTo(ConsumeResult.FAILURE);
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(event))))
                .isEqualTo(ConsumeResult.FAILURE);
    }

    @Test
    void discardsMalformedOrIncompletePayloadAsSuccess() {
        assertThat(consumer.consume(messageOf("{not-json"))).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf("{\"merchantId\":1001}"))).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf("{\"payOrderId\":2001}"))).isEqualTo(ConsumeResult.SUCCESS);
        verify(unpaidTimeoutService, never()).handleUnpaidTimeout(anyLong(), anyLong());
    }

    private static MessageView messageOf(String payload) {
        MessageView view = mock(MessageView.class);
        MessageId msgId = mock(MessageId.class);
        when(msgId.toString()).thenReturn("msg-1");
        when(view.getMessageId()).thenReturn(msgId);
        when(view.getBody()).thenReturn(ByteBuffer.wrap(payload.getBytes(StandardCharsets.UTF_8)));
        return view;
    }
}
