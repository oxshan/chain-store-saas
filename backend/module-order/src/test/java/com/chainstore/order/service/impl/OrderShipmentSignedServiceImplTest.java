package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.order.service.OrderAutoConfirmService;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderShipmentSignedServiceImplTest {

    private OrderAutoConfirmService autoConfirmService;
    private OrderShipmentSignedServiceImpl service;

    @BeforeEach
    void setUp() {
        autoConfirmService = mock(OrderAutoConfirmService.class);
        service = new OrderShipmentSignedServiceImpl(autoConfirmService);
    }

    @Test
    void runsInsideTargetMerchantContext() {
        AtomicReference<Long> capturedMerchant = new AtomicReference<>();
        when(autoConfirmService.shortenConfirmDeadlineOnAllSigned(2001L)).thenAnswer(invocation -> {
            capturedMerchant.set(MerchantContext.get());
            return true;
        });

        ShipmentSignedEvent event = ShipmentSignedEvent.builder()
                .eventId("evt-1")
                .merchantId(1001L)
                .shipmentId(3001L)
                .shopOrderId(2001L)
                .signedAt(LocalDateTime.of(2026, 12, 17, 10, 0))
                .build();

        assertThat(service.handleShipmentSigned(event)).isTrue();
        assertThat(capturedMerchant.get()).isEqualTo(1001L);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void ignoresNullOrIncompleteEvent() {
        assertThat(service.handleShipmentSigned(null)).isFalse();
        assertThat(service.handleShipmentSigned(ShipmentSignedEvent.builder().merchantId(1001L).build())).isFalse();
        assertThat(service.handleShipmentSigned(ShipmentSignedEvent.builder().shopOrderId(2001L).build())).isFalse();
        verify(autoConfirmService, never()).shortenConfirmDeadlineOnAllSigned(anyLong());
    }
}
