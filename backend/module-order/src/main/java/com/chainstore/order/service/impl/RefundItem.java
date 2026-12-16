package com.chainstore.order.service.impl;

record RefundItem(Long shopOrderId, Long itemOrderId, RefundShare original, RefundShare refunded,
        RefundShare pending) {

    RefundItem {
        if (shopOrderId == null || shopOrderId <= 0 || itemOrderId == null || itemOrderId <= 0
                || original == null || original.quantity() <= 0 || refunded == null || pending == null
                || pending.quantity() > original.quantity() - refunded.quantity()) {
            throw new IllegalArgumentException("商品退款记录与原始分摊不一致");
        }
        RefundShare remaining = original.minus(refunded).minus(pending);
        RefundShare empty = original.cumulative(0);
        if (refunded.quantity() == 0 && !empty.equals(refunded)
                || pending.quantity() == 0 && !empty.equals(pending)
                || remaining.quantity() == 0 && !empty.equals(remaining)) {
            throw new IllegalArgumentException("商品退款数量与金额不一致");
        }
    }

    RefundShare allocate(int quantity) {
        if (pending.quantity() != 0 || quantity <= 0 || quantity > original.quantity() - refunded.quantity()) {
            throw new IllegalArgumentException("商品存在进行中的售后或申请数量不正确");
        }
        return original.cumulative(refunded.quantity() + quantity).minus(refunded);
    }
}
