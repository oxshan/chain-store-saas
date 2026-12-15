package com.chainstore.order.service.impl;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

final class OrderPricingCalculator {

    private OrderPricingCalculator() {
    }

    static OrderPrice calculate(List<ShopQuote> quotes) {
        if (quotes.isEmpty()) {
            throw new IllegalArgumentException("计价至少需要一个店铺报价");
        }
        List<ShopPrice> shops = new ArrayList<>(quotes.size());
        PricingAmounts payment = PricingAmounts.freightOnly(0L);
        for (ShopQuote quote : quotes) {
            if (payment.couponAmount() > 0 && quote.couponAmount() > 0) {
                throw new IllegalArgumentException("一笔订单最多使用一张优惠券");
            }
            ShopPrice shop = calculateShop(quote);
            shops.add(shop);
            payment = payment.plus(shop.totals());
        }
        return new OrderPrice(shops, payment);
    }

    private static ShopPrice calculateShop(ShopQuote quote) {
        long[] weights = quote.items().stream().mapToLong(PricingLine::payableBeforePoints).toArray();
        long payable = 0;
        for (long weight : weights) {
            payable = Math.addExact(payable, weight);
        }
        if (quote.pointsAmount() > payable) {
            throw new IllegalArgumentException("积分抵扣金额不能超过券后商品金额");
        }
        long[] deductions = allocate(weights, payable, quote.pointsAmount());
        long[] points = allocate(weights, payable, quote.usablePoints());
        List<PricingAmounts> items = new ArrayList<>(weights.length);
        PricingAmounts shop = PricingAmounts.freightOnly(quote.pickup() ? 0L : quote.freightAmount());
        for (int index = 0; index < weights.length; index++) {
            PricingLine line = quote.items().get(index);
            PricingAmounts item = new PricingAmounts(line.quantity(), line.goodsAmount(),
                    line.fullReductionAmount(), line.couponAmount(), Math.toIntExact(points[index]),
                    deductions[index], 0L, weights[index] - deductions[index]);
            items.add(item);
            shop = shop.plus(item);
        }
        if (!shop.fullReductionAmount().equals(quote.fullReductionAmount())
                || !shop.couponAmount().equals(quote.couponAmount())) {
            throw new IllegalArgumentException("满减或优惠券的分摊合计与报价不一致");
        }
        return new ShopPrice(items, shop);
    }

    private static long[] allocate(long[] weights, long total, long value) {
        long[] shares = new long[weights.length];
        if (value == 0) {
            return shares;
        }
        long remaining = value;
        long laterWeight = total;
        for (int index = 0; index < weights.length; index++) {
            long weight = weights[index];
            if (weight == 0) {
                continue;
            }
            laterWeight -= weight;
            if (laterWeight == 0) {
                shares[index] = remaining;
                break;
            }
            long floor = BigInteger.valueOf(value).multiply(BigInteger.valueOf(weight))
                    .divide(BigInteger.valueOf(total)).longValueExact();
            shares[index] = value <= total ? Math.max(floor, remaining - laterWeight) : floor;
            remaining -= shares[index];
        }
        return shares;
    }
}
