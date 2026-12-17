package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.INVALID_QUANTITY;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleAvailabilityBO;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class AfterSaleEligibility {

    private AfterSaleEligibility() {
    }

    static void checkDeadline(Order shop, LocalDateTime now) {
        if (shop.getStatus() == OrderStatus.RECEIVED
                && (shop.getExpiredAt() == null || !shop.getExpiredAt().isAfter(now))) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    static AfterSaleAvailabilityBO availability(int quantity, AfterSaleProgressBO progress,
                                                int delivered, int reservedOnly, boolean verified) {
        int remaining = quantity - progress.getRefundedQuantity() - progress.getPendingQuantity();
        int unfulfilled = verified ? 0 : quantity - delivered - reservedOnly;
        boolean pending = progress.getPendingQuantity() > 0;
        return new AfterSaleAvailabilityBO(unfulfilled, remaining - unfulfilled, pending,
                verified && remaining > 0 && !pending);
    }

    static void validate(Map<Long, AfterSaleAvailabilityBO> available, AfterSaleType type,
                         List<AfterSaleSelectionBO> items) {
        if (type == null || items == null || items.isEmpty()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        Set<Long> selected = new HashSet<>();
        for (var item : items) {
            if (item == null || item.getItemOrderId() == null || !available.containsKey(item.getItemOrderId())) {
                throw new BizException(ORDER_NOT_FOUND);
            }
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BizException(INVALID_QUANTITY);
            }
            var row = available.get(item.getItemOrderId());
            int limit = switch (type) {
                case REFUND_ONLY -> row.getRefundOnlyQuantity();
                case RETURN_REFUND -> row.getReturnRefundQuantity();
            };
            if (!selected.add(item.getItemOrderId()) || item.getQuantity() > limit) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
    }
}
