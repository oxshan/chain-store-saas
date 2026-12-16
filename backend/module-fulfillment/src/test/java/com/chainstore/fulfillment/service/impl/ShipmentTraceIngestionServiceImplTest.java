package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.mq.MqOutbox;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackStates;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.mapper.ShipmentTraceMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentTrace;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

/** 物流轨迹去重哈希、幂等入库、首次签收发事件、重复签收不重发与异常状态判定单元测试。 */
class ShipmentTraceIngestionServiceImplTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), SHANGHAI);

    private ShipmentMapper shipmentMapper;
    private ShipmentTraceMapper traceMapper;
    private MqOutbox mqOutbox;
    private ShipmentTraceIngestionServiceImpl service;

    @BeforeEach
    void setUp() {
        shipmentMapper = mock(ShipmentMapper.class);
        traceMapper = mock(ShipmentTraceMapper.class);
        mqOutbox = mock(MqOutbox.class);
        LogisticsCompanyQueryMapper companyMapper = mock(LogisticsCompanyQueryMapper.class);
        LogisticsCompany company = new LogisticsCompany();
        company.setCode("SF");
        when(companyMapper.selectByProviderCode("shunfeng")).thenReturn(List.of(company));
        service = new ShipmentTraceIngestionServiceImpl(shipmentMapper, traceMapper, mqOutbox, FIXED_CLOCK, companyMapper);
    }

    @Test
    void computeTraceHashIsDeterministicAndSensitiveToTimeAndContext() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 16, 10, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 16, 10, 0, 1);

        String h1 = ShipmentTraceIngestionServiceImpl.computeTraceHash(t1, "快件已揽收");
        String h1Repeat = ShipmentTraceIngestionServiceImpl.computeTraceHash(t1, "快件已揽收");
        String hDifferentTime = ShipmentTraceIngestionServiceImpl.computeTraceHash(t2, "快件已揽收");
        String hDifferentContext = ShipmentTraceIngestionServiceImpl.computeTraceHash(t1, "快件已发出");

        assertThat(h1).hasSize(32).matches("[0-9a-f]{32}").isEqualTo(h1Repeat);
        assertThat(hDifferentTime).isNotEqualTo(h1);
        assertThat(hDifferentContext).isNotEqualTo(h1);
    }

    @Test
    void deduplicatesExistingHashesAndIgnoresConcurrentDuplicateKey() {
        Shipment shipment = deliveryShipment(1001L, 10L, 2001L, null);
        when(shipmentMapper.selectByIdForUpdate(1001L)).thenReturn(shipment);

        LocalDateTime t1 = LocalDateTime.of(2026, 12, 16, 9, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 16, 10, 0, 0);
        String h1 = ShipmentTraceIngestionServiceImpl.computeTraceHash(t1, "已揽收");
        when(traceMapper.selectExistingHashes(eq(1001L), anyCollection())).thenReturn(List.of(h1));
        when(traceMapper.insert(any(ShipmentTrace.class))).thenThrow(new DuplicateKeyException("dup"));

        TrackResult result = new TrackResult("shunfeng", "SF001", "0", false, List.of(
                new TrackNode(t2, "运输中", "0", "在途", "上海"),
                new TrackNode(t1, "已揽收", "1", "揽收", "杭州"),
                new TrackNode(t2, "运输中", "0", "在途", "上海")));

        service.applyTrackResult(1001L, result);

        verify(traceMapper, times(1)).insert(any(ShipmentTrace.class));
        verify(shipmentMapper).updateTrackStatus(
                eq(1001L), eq("0"), eq("在途"), eq(t2), isNull(), eq(LocalDateTime.now(FIXED_CLOCK)));
        verify(mqOutbox, never()).publish(any(), any(), any(), any());
    }

    @Test
    void firstSignedDeliveryPublishesShipmentSignedEventWithSignedTraceTime() {
        Shipment shipment = deliveryShipment(1002L, 20L, 2002L, null);
        when(shipmentMapper.selectByIdForUpdate(1002L)).thenReturn(shipment);
        when(traceMapper.selectExistingHashes(eq(1002L), anyCollection())).thenReturn(List.of());

        LocalDateTime signedTime = LocalDateTime.of(2026, 12, 16, 15, 30, 0);
        TrackResult result = new TrackResult("shunfeng", "SF002", "301", true, List.of(
                new TrackNode(signedTime, "本人已签收", "301", "本人签收", "上海,浦东新区"),
                new TrackNode(LocalDateTime.of(2026, 12, 16, 12, 0, 0), "派送中", "5", "派件", "上海,浦东新区")));

        service.applyTrackResult(1002L, result);

        verify(shipmentMapper).updateTrackStatus(
                eq(1002L), eq("301"), eq("本人签收"), eq(signedTime), eq(signedTime), eq(LocalDateTime.now(FIXED_CLOCK)));

        ArgumentCaptor<ShipmentSignedEvent> eventCaptor = ArgumentCaptor.forClass(ShipmentSignedEvent.class);
        verify(mqOutbox).publish(eq(ShipmentSignedEvent.TOPIC), isNull(), eq("shipment-signed:1002"), eventCaptor.capture());
        ShipmentSignedEvent event = eventCaptor.getValue();
        assertThat(event.getEventId()).isEqualTo("shipment-signed:1002");
        assertThat(event.getMerchantId()).isEqualTo(20L);
        assertThat(event.getShipmentId()).isEqualTo(1002L);
        assertThat(event.getShopOrderId()).isEqualTo(2002L);
        assertThat(event.getSignedAt()).isEqualTo(signedTime);
    }

    @Test
    void repeatSignedPushDoesNotRepublishEvent() {
        LocalDateTime firstSignedAt = LocalDateTime.of(2026, 12, 16, 15, 30, 0);
        Shipment shipment = deliveryShipment(1003L, 20L, 2003L, firstSignedAt);
        when(shipmentMapper.selectByIdForUpdate(1003L)).thenReturn(shipment);
        when(traceMapper.selectExistingHashes(eq(1003L), anyCollection())).thenReturn(List.of());

        TrackResult result = new TrackResult("shunfeng", "SF003", "3", true, List.of(
                new TrackNode(firstSignedAt, "已签收", "3", "签收", "上海")));

        service.applyTrackResult(1003L, result);

        verify(shipmentMapper).updateTrackStatus(
                eq(1003L), eq("3"), eq("签收"), eq(firstSignedAt), isNull(), eq(LocalDateTime.now(FIXED_CLOCK)));
        verify(mqOutbox, never()).publish(any(), any(), any(), any());
    }

    @Test
    void returnShipmentSignedRecordsSignedAtWithoutPublishingDeliverySignedEvent() {
        Shipment shipment = deliveryShipment(1004L, 20L, 2004L, null);
        shipment.setShipmentType(ShipmentType.RETURN.name());
        when(shipmentMapper.selectByIdForUpdate(1004L)).thenReturn(shipment);
        when(traceMapper.selectExistingHashes(eq(1004L), anyCollection())).thenReturn(List.of());

        LocalDateTime signedTime = LocalDateTime.of(2026, 12, 16, 14, 0, 0);
        TrackResult result = new TrackResult("shunfeng", "SF004", "3", true, List.of(
                new TrackNode(signedTime, "商家已签收退货", "3", "签收", "杭州")));

        service.applyTrackResult(1004L, result);

        verify(shipmentMapper).updateTrackStatus(
                eq(1004L), eq("3"), eq("签收"), eq(signedTime), eq(signedTime), eq(LocalDateTime.now(FIXED_CLOCK)));
        verify(mqOutbox, never()).publish(any(), any(), any(), any());
    }

    @Test
    void abnormalStatesReturnSignedRejectedAndReturningAreRecognized() {
        assertThat(TrackStates.isAbnormal("4")).isTrue();
        assertThat(TrackStates.isAbnormal("14")).isTrue();
        assertThat(TrackStates.isAbnormal("401")).isTrue();
        assertThat(TrackStates.isAbnormal("6")).isTrue();

        assertThat(TrackStates.isAbnormal("0")).isFalse();
        assertThat(TrackStates.isAbnormal("1")).isFalse();
        assertThat(TrackStates.isAbnormal("3")).isFalse();
        assertThat(TrackStates.isAbnormal("301")).isFalse();
        assertThat(TrackStates.isAbnormal("5")).isFalse();
        assertThat(TrackStates.isAbnormal(null)).isFalse();

        assertThat(TrackStates.defaultNameOf("14")).isEqualTo("拒签");
        assertThat(TrackStates.defaultNameOf("6")).isEqualTo("退回");
    }

    @Test
    void mismatchedProviderResponseOrNewCollisionCannotSignDelivery() {
        Shipment delivery = deliveryShipment(1001L, 10L, 2001L, null);
        when(shipmentMapper.selectByIdForUpdate(1001L)).thenReturn(delivery);
        assertThat(service.applyTrackResult(1001L, new TrackResult("shunfeng", "OTHER", "3", true, List.of())))
                .isFalse();
        assertThat(service.applyTrackResult(1001L, new TrackResult("other", "SF001", "3", true, List.of())))
                .isFalse();
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF", "SF001"))
                .thenReturn(List.of(delivery, new Shipment()));
        assertThat(service.applyTrackResult(1001L, new TrackResult("shunfeng", "SF001", "3", true, List.of())))
                .isFalse();
        verify(shipmentMapper, never()).updateTrackStatus(any(), any(), any(), any(), any(), any());
        verify(mqOutbox, never()).publish(any(), any(), any(), any());
    }

    private Shipment deliveryShipment(Long id, Long merchantId, Long shopOrderId, LocalDateTime signedAt) {
        Shipment s = new Shipment();
        s.setId(id);
        s.setMerchantId(merchantId);
        s.setShopOrderId(shopOrderId);
        s.setShipmentType(ShipmentType.DELIVERY.name());
        s.setPackageSeq(1);
        s.setCompanyCode("SF");
        s.setWaybillNo("SF%03d".formatted(id - 1000));
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF", s.getWaybillNo())).thenReturn(List.of(s));
        s.setSignedAt(signedAt);
        return s;
    }
}
