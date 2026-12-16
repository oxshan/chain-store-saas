package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.AfterSaleLineBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;
import org.junit.jupiter.api.Test;

class AfterSaleQueryChecksTest {
    private final AfterSaleRowBO sale = new AfterSaleRowBO();
    private final AfterSaleLineBO line = new AfterSaleLineBO();

    AfterSaleQueryChecksTest() {
        sale.setId(1L);
        sale.setShopOrderId(2L);
        sale.setStatus(AfterSaleStatus.PENDING_RECEIVE);
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setReturnCompanyCode("SF");
        sale.setReturnWaybillNo("A");
        sale.setFreightAmount(20L);
        sale.setPayAmount(120L);
        sale.setRefundAmount(120L);
        sale.setRefundPoints(5);
        line.setAfterSaleId(1L);
        line.setItemOrderId(3L);
        line.setQuantity(1);
        line.setOrderedQuantity(1);
        line.setRefundAmount(100L);
        line.setPayAmount(100L);
        line.setRefundPoints(5);
        line.setPointsUsed(5);
    }

    @Test
    void requiresExactFreightAndPointsAndDistinctItems() {
        assertThat(AfterSaleQueryChecks.freight(sale, List.of(line))).isEqualTo(20L);
        conflict(() -> AfterSaleQueryChecks.freight(sale, List.of()));
        conflict(() -> AfterSaleQueryChecks.freight(sale, List.of(line, line)));
        sale.setRefundAmount(119L);
        conflict(() -> AfterSaleQueryChecks.freight(sale, List.of(line)));
        sale.setRefundAmount(100L);
        assertThat(AfterSaleQueryChecks.freight(sale, List.of(line))).isZero();
        sale.setRefundPoints(4);
        conflict(() -> AfterSaleQueryChecks.freight(sale, List.of(line)));
    }

    @Test
    void zeroCashAndMaximumAmountDoNotOverflow() {
        sale.setRefundAmount(0L);
        line.setRefundAmount(0L);
        assertThat(AfterSaleQueryChecks.freight(sale, List.of(line))).isZero();
        sale.setPayAmount(Long.MAX_VALUE);
        sale.setRefundAmount(Long.MAX_VALUE);
        line.setRefundAmount(Long.MAX_VALUE);
        line.setPayAmount(Long.MAX_VALUE);
        assertThat(AfterSaleQueryChecks.freight(sale, List.of(line))).isZero();
        line.setQuantity(2);
        conflict(() -> AfterSaleQueryChecks.freight(sale, List.of(line)));
    }

    @Test
    void rejectsWrongShipmentTypeSaleItemsAndTraceIdentity() {
        var item = new ShipmentItemDTO(5L, 4L, 3L, 1);
        var shipment = ShipmentDTO.builder().id(4L).afterSaleId(1L).shopOrderId(2L).shipmentType(ShipmentType.RETURN)
                .companyCode("SF").waybillNo("A").items(List.of(item)).build();
        AfterSaleQueryChecks.shipment(sale, List.of(line), shipment);
        shipment.setAfterSaleId(6L);
        conflict(() -> AfterSaleQueryChecks.shipment(sale, List.of(line), shipment));
        shipment.setAfterSaleId(1L);
        shipment.setShipmentType(ShipmentType.DELIVERY);
        conflict(() -> AfterSaleQueryChecks.shipment(sale, List.of(line), shipment));
        shipment.setShipmentType(ShipmentType.RETURN);
        item.setItemOrderId(8L);
        conflict(() -> AfterSaleQueryChecks.shipment(sale, List.of(line), shipment));
        var trace = ShipmentTraceSummaryDTO.builder().shipmentId(4L).shipmentType(ShipmentType.RETURN)
                .companyCode("SF").waybillNo("B").shopOrderId(2L).build();
        conflict(() -> AfterSaleQueryChecks.trace(shipment, trace));
        trace.setWaybillNo("A");
        trace.setCompanyCode("OTHER");
        conflict(() -> AfterSaleQueryChecks.trace(shipment, trace));
        trace.setCompanyCode("sf");
        AfterSaleQueryChecks.trace(shipment, trace);
        trace.setShipmentId(7L);
        conflict(() -> AfterSaleQueryChecks.trace(shipment, trace));
    }

    private void conflict(Runnable check) {
        assertThatExceptionOfType(BizException.class).isThrownBy(check::run)
                .extracting(BizException::errorCode).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT);
    }
}
