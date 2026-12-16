package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 包裹创建后自动订阅物流轨迹单元测试。 */
class ShipmentTrackSubscribeServiceImplTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneId.of("Asia/Shanghai"));

    private ShipmentMapper shipmentMapper;
    private LogisticsCompanyQueryMapper companyMapper;
    private LogisticsTracker tracker;
    private ShipmentTrackSubscribeServiceImpl service;

    @BeforeEach
    void setUp() {
        shipmentMapper = mock(ShipmentMapper.class);
        companyMapper = mock(LogisticsCompanyQueryMapper.class);
        tracker = mock(LogisticsTracker.class);
        service = new ShipmentTrackSubscribeServiceImpl(shipmentMapper, companyMapper, tracker, FIXED_CLOCK);
    }

    @Test
    void subscribesUnsubscribedShipmentAndMarksSubscribed() {
        Shipment shipment = new Shipment();
        shipment.setId(3001L);
        shipment.setMerchantId(101L);
        shipment.setCompanyCode("SF");
        shipment.setWaybillNo("SF3001");
        shipment.setTrackSubscribed(false);
        when(shipmentMapper.selectById(3001L)).thenReturn(shipment);

        LogisticsCompany sf = new LogisticsCompany();
        sf.setCode("SF");
        sf.setProviderCode("shunfeng");
        when(companyMapper.selectByCode("SF")).thenReturn(sf);

        service.handleShipmentCreated(ShipmentCreatedEvent.builder()
                .merchantId(101L)
                .shipmentId(3001L)
                .shopOrderId(9001L)
                .shipmentType(ShipmentType.DELIVERY)
                .companyCode("SF")
                .waybillNo("SF3001")
                .build());

        verify(tracker).subscribe(new TrackSubscription("shunfeng", "SF3001", null));
        verify(shipmentMapper).markTrackSubscribed(eq(3001L), eq(LocalDateTime.now(FIXED_CLOCK)));
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void skipsAlreadySubscribedShipmentIdempotently() {
        Shipment shipment = new Shipment();
        shipment.setId(3002L);
        shipment.setMerchantId(101L);
        shipment.setCompanyCode("SF");
        shipment.setWaybillNo("SF3002");
        shipment.setTrackSubscribed(true);
        when(shipmentMapper.selectById(3002L)).thenReturn(shipment);

        service.handleShipmentCreated(ShipmentCreatedEvent.builder()
                .merchantId(101L)
                .shipmentId(3002L)
                .build());

        verify(tracker, never()).subscribe(any());
        verify(shipmentMapper, never()).markTrackSubscribed(any(), any());
    }

    @Test
    void propagatesLogisticsTrackExceptionForConsumerRetry() {
        Shipment shipment = new Shipment();
        shipment.setId(3003L);
        shipment.setMerchantId(101L);
        shipment.setCompanyCode("SF");
        shipment.setWaybillNo("SF3003");
        shipment.setTrackSubscribed(false);
        when(shipmentMapper.selectById(3003L)).thenReturn(shipment);

        LogisticsCompany sf = new LogisticsCompany();
        sf.setCode("SF");
        sf.setProviderCode("shunfeng");
        when(companyMapper.selectByCode("SF")).thenReturn(sf);

        doThrow(new LogisticsTrackException("500", "timeout")).when(tracker).subscribe(any());

        assertThatThrownBy(() -> service.handleShipmentCreated(ShipmentCreatedEvent.builder()
                .merchantId(101L)
                .shipmentId(3003L)
                .build()))
                .isInstanceOf(LogisticsTrackException.class);
        verify(shipmentMapper, never()).markTrackSubscribed(any(), any());
        assertThat(MerchantContext.get()).isNull();
    }
}
