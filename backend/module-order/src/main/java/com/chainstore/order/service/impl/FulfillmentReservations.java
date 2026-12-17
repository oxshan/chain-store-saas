package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class FulfillmentReservations {

    private FulfillmentReservations() {
    }

    static FulfillmentQuantitiesBO calculate(Order shop, List<Order> items, List<AfterSale> sales,
                                        List<AfterSaleItem> lines, AfterSaleReviewBO review,
                                        Map<Long, Integer> shipped) {
        if (!review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus())
                || !review.getItems().keySet().containsAll(shipped.keySet())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        Map<Long, AfterSaleStatus> refundOnly = new HashMap<>();
        for (AfterSale sale : sales) {
            if (sale.getStatus() == AfterSaleStatus.REJECTED || sale.getStatus() == AfterSaleStatus.CANCELLED) {
                continue;
            }
            if (sale.getType() == AfterSaleType.REFUND_ONLY) {
                if (sale.getStatus() != AfterSaleStatus.REFUNDING && sale.getStatus() != AfterSaleStatus.REFUNDED) {
                    throw new BizException(ORDER_STATUS_CONFLICT);
                }
                refundOnly.put(sale.getId(), sale.getStatus());
            } else if (sale.getType() != AfterSaleType.RETURN_REFUND) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
        Map<Long, Integer> reserved = new HashMap<>();
        Map<Long, Integer> refundedOnly = new HashMap<>();
        for (AfterSaleItem line : lines) {
            AfterSaleStatus status = refundOnly.get(line.getAfterSaleId());
            if (status != null) {
                reserved.merge(line.getItemOrderId(), line.getQuantity(), Math::addExact);
            }
            if (status == AfterSaleStatus.REFUNDED) {
                refundedOnly.merge(line.getItemOrderId(), line.getQuantity(), Math::addExact);
            }
        }
        for (Order item : items) {
            var progress = review.getItems().get(item.getId());
            int delivered = shipped.getOrDefault(item.getId(), 0);
            int unfulfilled = reserved.getOrDefault(item.getId(), 0);
            int returns = progress.getRefundedQuantity() + progress.getPendingQuantity() - unfulfilled;
            if (returns < 0 || returns > delivered || delivered > item.getQuantity() - unfulfilled
                    || progress.getRefundedQuantity() != item.getRefundedQuantity()
                    || progress.getRefundedAmount() != item.getRefundedAmount()
                    || !progress.reverseStatus(item.getQuantity()).equals(item.getReverseStatus())) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
        return new FulfillmentQuantitiesBO(Map.copyOf(reserved), Map.copyOf(refundedOnly));
    }
}
