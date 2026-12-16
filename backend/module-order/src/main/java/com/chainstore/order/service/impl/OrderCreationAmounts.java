package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;

final class OrderCreationAmounts {

    private OrderCreationAmounts() {
    }

    static void check(CheckoutBO checkout, boolean pickup) {
        var quote = checkout.getQuote();
        var items = checkout.getItems();
        if (quote == null || quote.getTotals() == null || quote.getItems() == null
                || quote.getPromotionDetail() == null || quote.getPromotionDetail().isBlank()
                || items == null || items.isEmpty() || items.size() != quote.getItems().size()) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        Long freight = quote.getTotals().freightAmount();
        if (freight == null || freight < 0 || (pickup && freight != 0)) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        PricingAmounts sum = PricingAmounts.freightOnly(freight);
        for (int index = 0; index < items.size(); index++) {
            PricingAmounts amounts = quote.getItems().get(index);
            checkLine(items.get(index), amounts);
            sum = sum.plus(amounts);
        }
        if (!sum.equals(quote.getTotals())) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
    }

    private static void checkLine(CheckoutItemBO item, PricingAmounts amounts) {
        if (item == null || item.getSku() == null || item.getSku().getPrice() == null
                || item.getSku().getProductId() == null || item.getSku().getSkuId() == null
                || item.getSku().getHqProductId() == null || item.getSku().getHqSkuId() == null || amounts == null
                || amounts.quantity() != item.getQty() || amounts.goodsAmount() == null
                || amounts.fullReductionAmount() == null || amounts.couponAmount() == null
                || amounts.pointsUsed() < 0 || amounts.pointsAmount() == null || amounts.pointsAmount() < 0
                || amounts.freightAmount() == null || amounts.freightAmount() != 0
                || amounts.payAmount() == null || amounts.payAmount() < 0) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        var line = new PricingLine(item.getSku().getPrice(), item.getQty(),
                amounts.fullReductionAmount(), amounts.couponAmount());
        if (line.goodsAmount() != amounts.goodsAmount()
                || line.payableBeforePoints() - amounts.pointsAmount() != amounts.payAmount()) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
    }
}
