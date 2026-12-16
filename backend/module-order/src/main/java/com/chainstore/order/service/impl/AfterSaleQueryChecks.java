package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.bo.AfterSaleLineBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class AfterSaleQueryChecks {
    private AfterSaleQueryChecks() {
    }

    static long freight(AfterSaleRowBO sale, List<AfterSaleLineBO> lines) {
        require(!lines.isEmpty() && sale.getRefundAmount() >= 0 && sale.getRefundAmount() <= sale.getPayAmount()
                && sale.getFreightAmount() >= 0 && sale.getRefundPoints() >= 0);
        require(sale.getType() != AfterSaleType.REFUND_ONLY || switch (sale.getStatus()) {
            case REFUNDING, REFUNDED, CANCELLED -> true;
            default -> false;
        });
        long remaining = sale.getRefundAmount();
        int points = sale.getRefundPoints();
        Set<Long> items = new HashSet<>();
        for (var line : lines) {
            require(sale.getId().equals(line.getAfterSaleId()) && items.add(line.getItemOrderId())
                    && line.getOrderedQuantity() != null && line.getQuantity() > 0
                    && line.getQuantity() <= line.getOrderedQuantity() && line.getRefundAmount() >= 0
                    && line.getRefundAmount() <= line.getPayAmount() && line.getRefundAmount() <= remaining
                    && line.getRefundPoints() >= 0 && line.getRefundPoints() <= line.getPointsUsed()
                    && line.getRefundPoints() <= points);
            remaining -= line.getRefundAmount();
            points -= line.getRefundPoints();
        }
        require(points == 0 && (remaining == 0 || remaining == sale.getFreightAmount()));
        return remaining;
    }

    static void shipment(AfterSaleRowBO sale, List<AfterSaleLineBO> lines, ShipmentDTO shipment) {
        if (shipment == null) {
            require(sale.getReturnWaybillNo() == null && sale.getReturnCompanyCode() == null
                    && sale.getStatus() != AfterSaleStatus.PENDING_RECEIVE);
            return;
        }
        require(sale.getType() == AfterSaleType.RETURN_REFUND && shipment.getId() != null
                && sale.getStatus() != AfterSaleStatus.PENDING_REVIEW && sale.getStatus() != AfterSaleStatus.PENDING_RETURN
                && shipment.getShipmentType() == ShipmentType.RETURN && sale.getId().equals(shipment.getAfterSaleId())
                && sale.getShopOrderId().equals(shipment.getShopOrderId())
                && shipment.getCompanyCode() != null
                && shipment.getCompanyCode().equalsIgnoreCase(sale.getReturnCompanyCode())
                && shipment.getWaybillNo() != null && shipment.getWaybillNo().equals(sale.getReturnWaybillNo())
                && shipment.getItems() != null);
        var quantities = new HashMap<Long, Integer>();
        for (var line : lines) {
            quantities.put(line.getItemOrderId(), line.getQuantity());
        }
        for (var item : shipment.getItems()) {
            require(shipment.getId().equals(item.getShipmentId())
                    && quantities.remove(item.getItemOrderId(), item.getQuantity()));
        }
        require(quantities.isEmpty());
    }

    static void trace(ShipmentDTO shipment, ShipmentTraceSummaryDTO trace) {
        require(trace != null && trace.getShipmentType() == ShipmentType.RETURN
                && shipment.getId().equals(trace.getShipmentId())
                && shipment.getShopOrderId().equals(trace.getShopOrderId())
                && shipment.getCompanyCode().equalsIgnoreCase(trace.getCompanyCode())
                && shipment.getWaybillNo().equals(trace.getWaybillNo()));
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
