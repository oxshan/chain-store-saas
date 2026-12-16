package com.chainstore.order.convert;

import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.bo.AfterSaleLineBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.dto.AfterSaleDetailRspDTO;
import com.chainstore.order.dto.AfterSaleQueryItemRspDTO;
import com.chainstore.order.dto.AfterSaleSummaryRspDTO;
import com.chainstore.order.enums.AfterSaleEvent;
import java.util.List;

public final class AfterSaleQueryConvert {
    private AfterSaleQueryConvert() {
    }

    public static AfterSaleSummaryRspDTO summary(AfterSaleRowBO sale, String locationName) {
        return AfterSaleSummaryRspDTO.builder()
                .id(sale.getId()).afterSaleNo(sale.getAfterSaleNo())
                .shopOrderId(sale.getShopOrderId()).orderNo(sale.getOrderNo())
                .locationId(sale.getLocationId()).locationName(locationName)
                .type(sale.getType()).status(sale.getStatus()).createdAt(sale.getCreatedAt())
                .refundAmount(sale.getRefundAmount()).refundPoints(sale.getRefundPoints()).build();
    }

    public static AfterSaleDetailRspDTO detail(AfterSaleRowBO sale, AfterSaleSummaryRspDTO summary,
            List<AfterSaleLineBO> lines, long freight, List<AfterSaleEvent> actions,
            ShipmentDTO shipment, ShipmentTraceSummaryDTO trace) {
        return AfterSaleDetailRspDTO.builder().summary(summary).reason(sale.getReason())
                .description(sale.getDescription()).rejectReason(sale.getRejectReason())
                .refundFreightAmount(freight).items(lines.stream().map(AfterSaleQueryConvert::item).toList())
                .reviewedAt(sale.getReviewedAt()).shippedAt(shipment == null ? null : shipment.getShippedAt())
                .refundedAt(sale.getRefundedAt()).allowedActions(actions).returnShipment(trace).build();
    }

    private static AfterSaleQueryItemRspDTO item(AfterSaleLineBO line) {
        return AfterSaleQueryItemRspDTO.builder().itemOrderId(line.getItemOrderId())
                .title(line.getTitle()).specText(line.getSpecText()).quantity(line.getQuantity())
                .orderItemPayAmount(line.getPayAmount()).refundAmount(line.getRefundAmount())
                .refundPoints(line.getRefundPoints()).build();
    }
}
