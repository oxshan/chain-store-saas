package com.chainstore.order.service.impl;

record RefundItem(Long shopOrderId, Long itemOrderId, RefundShare original, RefundShare refunded,
        RefundShare pending) {

    RefundItem {
        if (shopOrderId == null || shopOrderId <= 0 || itemOrderId == null || itemOrderId <= 0
                || original == null || original.quantity() <= 0 || refunded == null || pending == null
                || pending.quantity() > original.quantity() - refunded.quantity()
                || !original.cumulative(refunded.quantity()).equals(refunded)
                || !original.cumulative(refunded.quantity() + pending.quantity()).minus(refunded).equals(pending)) {
            throw new IllegalArgumentException("商品退款记录与原始分摊不一致");
        }
    }

    RefundShare allocate(int quantity) {
        if (pending.quantity() != 0 || quantity <= 0 || quantity > original.quantity() - refunded.quantity()) {
            throw new IllegalArgumentException("商品存在进行中的售后或申请数量不正确");
        }
        return original.cumulative(refunded.quantity() + quantity).minus(refunded);
    }
}
