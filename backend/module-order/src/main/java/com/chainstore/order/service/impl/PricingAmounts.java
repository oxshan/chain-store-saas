package com.chainstore.order.service.impl;

public record PricingAmounts(int quantity, Long goodsAmount, Long fullReductionAmount, Long couponAmount,
        int pointsUsed, Long pointsAmount, Long freightAmount, Long payAmount) {

    public long promotionAmount() {
        return Math.addExact(fullReductionAmount, couponAmount);
    }

    static PricingAmounts freightOnly(long freightAmount) {
        return new PricingAmounts(0, 0L, 0L, 0L, 0, 0L, freightAmount, freightAmount);
    }

    PricingAmounts plus(PricingAmounts other) {
        return new PricingAmounts(
                Math.addExact(quantity, other.quantity),
                Math.addExact(goodsAmount, other.goodsAmount),
                Math.addExact(fullReductionAmount, other.fullReductionAmount),
                Math.addExact(couponAmount, other.couponAmount),
                Math.addExact(pointsUsed, other.pointsUsed),
                Math.addExact(pointsAmount, other.pointsAmount),
                Math.addExact(freightAmount, other.freightAmount),
                Math.addExact(payAmount, other.payAmount));
    }
}
