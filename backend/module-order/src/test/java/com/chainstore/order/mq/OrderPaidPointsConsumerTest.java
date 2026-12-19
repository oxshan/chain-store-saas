package com.chainstore.order.mq;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.service.OrderPaidPointsService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageId;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OrderPaidPointsConsumerTest {

    private OrderPaidPointsService orderPaidPointsService;
    private JsonMapper jsonMapper;
    private OrderPaidPointsConsumer consumer;

    @BeforeEach
    void setUp() {
        orderPaidPointsService = mock(OrderPaidPointsService.class);
        jsonMapper = JsonMapper.builder().build();
        consumer = new OrderPaidPointsConsumer(orderPaidPointsService, jsonMapper);
    }

    @Test
    void delegatesValidEventAndReturnsSuccess() {
        OrderPaidEvent event = new OrderPaidEvent(
                1001L, 2001L, "202612180001", LocalDateTime.of(2026, 12, 18, 10, 30, 0));
        when(orderPaidPointsService.handleOrderPaid(event)).thenReturn(123);

        ConsumeResult result = consumer.consume(messageOf(jsonMapper.writeValueAsString(event)));

        assertThat(result).isEqualTo(ConsumeResult.SUCCESS);
        verify(orderPaidPointsService).handleOrderPaid(event);
    }

    @Test
    void discardsMalformedOrNullPayloadAsSuccessWithoutCallingService() {
        assertThat(consumer.consume(messageOf("{not-json"))).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf("null"))).isEqualTo(ConsumeResult.SUCCESS);

        verify(orderPaidPointsService, never()).handleOrderPaid(any());
    }

    @Test
    void returnsSuccessOnDeterministicBizExceptionToAvoidInfiniteRetry() {
        OrderPaidEvent missingOrder = new OrderPaidEvent(
                1001L, 2002L, "202612180002", LocalDateTime.of(2026, 12, 18, 10, 31, 0));
        OrderPaidEvent closedOrAfterSale = new OrderPaidEvent(
                1001L, 2003L, "202612180003", LocalDateTime.of(2026, 12, 18, 10, 32, 0));
        when(orderPaidPointsService.handleOrderPaid(missingOrder))
                .thenThrow(new BizException(ORDER_NOT_FOUND));
        when(orderPaidPointsService.handleOrderPaid(closedOrAfterSale))
                .thenThrow(new BizException(ORDER_STATUS_CONFLICT));

        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(missingOrder))))
                .isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(closedOrAfterSale))))
                .isEqualTo(ConsumeResult.SUCCESS);

        verify(orderPaidPointsService).handleOrderPaid(missingOrder);
        verify(orderPaidPointsService).handleOrderPaid(closedOrAfterSale);
    }

    @Test
    void returnsFailureOnTransientRuntimeExceptionToTriggerRetry() {
        OrderPaidEvent event = new OrderPaidEvent(
                1001L, 2004L, "202612180004", LocalDateTime.of(2026, 12, 18, 10, 33, 0));
        when(orderPaidPointsService.handleOrderPaid(event))
                .thenThrow(new IllegalStateException("db lock wait timeout"));

        ConsumeResult result = consumer.consume(messageOf(jsonMapper.writeValueAsString(event)));

        assertThat(result).isEqualTo(ConsumeResult.FAILURE);
        verify(orderPaidPointsService).handleOrderPaid(event);
    }

    private static MessageView messageOf(String payload) {
        MessageView view = mock(MessageView.class);
        MessageId msgId = mock(MessageId.class);
        when(msgId.toString()).thenReturn("msg-points-1");
        when(view.getMessageId()).thenReturn(msgId);
        when(view.getBody()).thenReturn(ByteBuffer.wrap(payload.getBytes(StandardCharsets.UTF_8)));
        return view;
    }
}
