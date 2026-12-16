package com.chainstore.order.service.impl;

import java.util.List;
import java.util.Objects;

record RefundShop(RefundLimit shop, Long payOrderId, int quantity, Long freightAmount,
        Long refundedFreightAmount, Long pendingFreightAmount, List<RefundItem> items) {

    RefundShop {
        if (shop == null || payOrderId == null || payOrderId <= 0 || quantity <= 0
                || freightAmount == null || freightAmount < 0 || refundedFreightAmount == null
                || pendingFreightAmount == null || items == null || items.isEmpty() || items.stream().anyMatch(Objects::isNull)
                || refundedFreightAmount != 0 && !refundedFreightAmount.equals(freightAmount)
                || pendingFreightAmount != 0 && !pendingFreightAmount.equals(freightAmount)
                || refundedFreightAmount != 0 && pendingFreightAmount != 0) {
            throw new IllegalArgumentException("店铺退款快照无效");
        }
        items = List.copyOf(items);
    }
}
