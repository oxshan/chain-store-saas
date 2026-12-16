package com.chainstore.order.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.order.service.OrderShipmentSignedService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageId;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ShipmentSignedConsumerTest {

    private OrderShipmentSignedService shipmentSignedService;
    private JsonMapper jsonMapper;
    private ShipmentSignedConsumer consumer;

    @BeforeEach
    void setUp() {
        shipmentSignedService = mock(OrderShipmentSignedService.class);
        jsonMapper = JsonMapper.builder().build();
        consumer = new ShipmentSignedConsumer(shipmentSignedService, jsonMapper);
    }

    @Test
    void delegatesValidEventAndReturnsSuccess() {
        ShipmentSignedEvent event = ShipmentSignedEvent.builder()
                .eventId("evt-1")
                .merchantId(1001L)
                .shipmentId(3001L)
                .shopOrderId(2001L)
                .signedAt(LocalDateTime.of(2026, 12, 17, 10, 0))
                .build();
        when(shipmentSignedService.handleShipmentSigned(event)).thenReturn(true);

        ConsumeResult result = consumer.consume(messageOf(jsonMapper.writeValueAsString(event)));

        assertThat(result).isEqualTo(ConsumeResult.SUCCESS);
        verify(shipmentSignedService).handleShipmentSigned(event);
    }

    @Test
    void returnsFailureOnTransientException() {
        ShipmentSignedEvent event = ShipmentSignedEvent.builder()
                .eventId("evt-2")
                .merchantId(1001L)
                .shipmentId(3002L)
                .shopOrderId(2002L)
                .signedAt(LocalDateTime.of(2026, 12, 17, 10, 0))
                .build();
        when(shipmentSignedService.handleShipmentSigned(event))
                .thenThrow(new IllegalStateException("lock timeout"));

        ConsumeResult result = consumer.consume(messageOf(jsonMapper.writeValueAsString(event)));

        assertThat(result).isEqualTo(ConsumeResult.FAILURE);
    }

    @Test
    void discardsMalformedOrIncompletePayloadAsSuccess() {
        assertThat(consumer.consume(messageOf("bad-json"))).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf("{\"merchantId\":1001}"))).isEqualTo(ConsumeResult.SUCCESS);
        assertThat(consumer.consume(messageOf("{\"shopOrderId\":2001}"))).isEqualTo(ConsumeResult.SUCCESS);
        verify(shipmentSignedService, never()).handleShipmentSigned(any());
    }

    private static MessageView messageOf(String payload) {
        MessageView view = mock(MessageView.class);
        MessageId msgId = mock(MessageId.class);
        when(msgId.toString()).thenReturn("msg-2");
        when(view.getMessageId()).thenReturn(msgId);
        when(view.getBody()).thenReturn(ByteBuffer.wrap(payload.getBytes(StandardCharsets.UTF_8)));
        return view;
    }
}
