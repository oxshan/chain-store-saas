package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentItemMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentItem;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ShipmentApiImplTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-16T08:30:00Z"), ZoneId.of("Asia/Shanghai"));

    private ShipmentMapper shipmentMapper;
    private ShipmentItemMapper shipmentItemMapper;
    private LogisticsCompanyQueryMapper companyMapper;
    private ShipmentApiImpl api;

    @BeforeEach
    void setUp() {
        shipmentMapper = mock(ShipmentMapper.class);
        shipmentItemMapper = mock(ShipmentItemMapper.class);
        companyMapper = mock(LogisticsCompanyQueryMapper.class);
        api = new ShipmentApiImpl(shipmentMapper, shipmentItemMapper, companyMapper, FIXED_CLOCK, mock(MqOutbox.class));
    }

    @Test
    void rejectsInvalidReturnIdentityWaybillAndQuantityOverflow() {
        CreateReturnShipmentCmd cmd = CreateReturnShipmentCmd.builder()
                .shopOrderId(10L).companyCode("SF").waybillNo("R".repeat(64))
                .items(List.of(new ShipmentItemCmd(1L, Integer.MAX_VALUE), new ShipmentItemCmd(1L, 1))).build();
        assertThatThrownBy(() -> api.createReturnShipment(cmd))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.RETURN_SHIPMENT_INVALID));
        cmd.setAfterSaleId(11L);
        assertThatThrownBy(() -> api.createReturnShipment(cmd))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID));
        cmd.setWaybillNo("R".repeat(65));
        assertThatThrownBy(() -> api.createReturnShipment(cmd))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.RETURN_SHIPMENT_INVALID));
    }

    @Test
    void createDeliveryShipmentRejectsEmptyItemsInvalidQtyAndUnknownCompany() {
        assertThatThrownBy(() -> api.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                .shopOrderId(100L)
                .companyCode("SF")
                .waybillNo("SF123456")
                .items(List.of())
                .build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_ITEMS_EMPTY);

        assertThatThrownBy(() -> api.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                .shopOrderId(100L)
                .companyCode("SF")
                .waybillNo("SF123456")
                .items(List.of(ShipmentItemCmd.builder().itemOrderId(1L).quantity(0).build()))
                .build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID);

        when(companyMapper.selectEnabledByCode("UNKNOWN")).thenReturn(null);
        assertThatThrownBy(() -> api.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                .shopOrderId(100L)
                .companyCode("UNKNOWN")
                .waybillNo("NO123")
                .items(List.of(ShipmentItemCmd.builder().itemOrderId(1L).quantity(2).build()))
                .build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
    }

    @Test
    void createDeliveryShipmentIncrementsPackageSeqAndMergesDuplicateItemOrders() {
        LogisticsCompany sf = new LogisticsCompany();
        sf.setCode("SF");
        sf.setName("顺丰速运");
        sf.setEnabled(true);

        when(companyMapper.selectEnabledByCode("SF")).thenReturn(sf);
        when(shipmentMapper.selectMaxPackageSeq(100L, "DELIVERY")).thenReturn(2);
        when(shipmentMapper.insert(any(Shipment.class))).thenAnswer(inv -> {
            Shipment s = inv.getArgument(0);
            s.setId(500L);
            return 1;
        });
        AtomicLong itemIdSeq = new AtomicLong(600L);
        when(shipmentItemMapper.insert(any(ShipmentItem.class))).thenAnswer(inv -> {
            ShipmentItem item = inv.getArgument(0);
            item.setId(itemIdSeq.incrementAndGet());
            return 1;
        });

        ShipmentDTO dto = api.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                .shopOrderId(100L)
                .companyCode("SF")
                .waybillNo(" SF999888 ")
                .shippedBy(77L)
                .items(List.of(
                        ShipmentItemCmd.builder().itemOrderId(1001L).quantity(2).build(),
                        ShipmentItemCmd.builder().itemOrderId(1002L).quantity(1).build(),
                        ShipmentItemCmd.builder().itemOrderId(1001L).quantity(3).build()))
                .build());

        assertThat(dto.getId()).isEqualTo(500L);
        assertThat(dto.getPackageSeq()).isEqualTo(3);
        assertThat(dto.getShipmentType()).isEqualTo(ShipmentType.DELIVERY);
        assertThat(dto.getCompanyCode()).isEqualTo("SF");
        assertThat(dto.getCompanyName()).isEqualTo("顺丰速运");
        assertThat(dto.getWaybillNo()).isEqualTo("SF999888");
        assertThat(dto.getShippedAt()).isEqualTo(LocalDateTime.now(FIXED_CLOCK));
        assertThat(dto.getItems()).hasSize(2);
        assertThat(dto.getItems().get(0).getItemOrderId()).isEqualTo(1001L);
        assertThat(dto.getItems().get(0).getQuantity()).isEqualTo(5);
        assertThat(dto.getItems().get(1).getItemOrderId()).isEqualTo(1002L);
        assertThat(dto.getItems().get(1).getQuantity()).isEqualTo(1);
        verify(shipmentItemMapper, times(2)).insert(any(ShipmentItem.class));
    }
}
