package com.chainstore.order.service.impl;

import java.util.List;

record ShopQuote(List<PricingLine> items, Long fullReductionAmount, Long couponAmount,
        int usablePoints, Long pointsAmount, boolean pickup, Long freightAmount) {

    ShopQuote {
        items = List.copyOf(items);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("店铺报价至少需要一个商品行");
        }
        if (fullReductionAmount < 0 || couponAmount < 0 || freightAmount < 0) {
            throw new IllegalArgumentException("优惠金额和运费不能为负");
        }
        if (usablePoints < 0 || pointsAmount < 0 || (usablePoints == 0) != (pointsAmount == 0)) {
            throw new IllegalArgumentException("积分数量和抵扣金额须同时为正或同时为零");
        }
    }
}
