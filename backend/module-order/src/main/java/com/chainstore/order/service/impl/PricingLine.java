package com.chainstore.order.service.impl;

record PricingLine(Long skuPrice, int quantity, Long fullReductionAmount, Long couponAmount) {

    PricingLine {
        if (skuPrice < 0 || quantity <= 0 || fullReductionAmount < 0 || couponAmount < 0) {
            throw new IllegalArgumentException("商品单价和优惠金额不能为负，数量必须为正");
        }
        long afterReduction = Math.multiplyExact(skuPrice, quantity) - fullReductionAmount;
        if (couponAmount > afterReduction) {
            throw new IllegalArgumentException("商品行优惠不能超过该行可抵扣金额");
        }
    }

    long goodsAmount() {
        return Math.multiplyExact(skuPrice, quantity);
    }

    long payableBeforePoints() {
        return goodsAmount() - fullReductionAmount - couponAmount;
    }
}
