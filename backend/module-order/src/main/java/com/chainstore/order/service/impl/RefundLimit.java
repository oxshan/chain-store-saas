package com.chainstore.order.service.impl;

record RefundLimit(Long orderId, Long payAmount, Long refundedAmount, Long pendingAmount) {

    RefundLimit {
        if (orderId == null || orderId <= 0 || payAmount == null || payAmount < 0
                || refundedAmount == null || refundedAmount < 0 || pendingAmount == null || pendingAmount < 0
                || pendingAmount > payAmount - refundedAmount) {
            throw new IllegalArgumentException("退款额度无效");
        }
    }

    void check(long amount) {
        if (amount < 0 || amount > payAmount - refundedAmount - pendingAmount) {
            throw new IllegalArgumentException("申请金额超过剩余可退额度");
        }
    }
}
