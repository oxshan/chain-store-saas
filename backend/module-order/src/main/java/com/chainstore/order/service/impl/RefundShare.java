package com.chainstore.order.service.impl;

import java.math.BigInteger;

record RefundShare(int quantity, Long payAmount, Long promotionAmount, Long fullReductionAmount,
        Long couponAmount, int pointsUsed, Long pointsAmount, Integer earnedPoints) {

    RefundShare {
        if (quantity < 0 || payAmount == null || payAmount < 0 || promotionAmount == null || promotionAmount < 0
                || pointsUsed < 0 || pointsAmount == null || pointsAmount < 0
                || earnedPoints != null && earnedPoints < 0
                || (fullReductionAmount == null) != (couponAmount == null)
                || fullReductionAmount != null && (fullReductionAmount < 0 || couponAmount < 0
                        || promotionAmount - fullReductionAmount != couponAmount)) {
            throw new IllegalArgumentException("退款分摊数据无效");
        }
    }

    RefundShare cumulative(int count) {
        if (quantity == 0 || count < 0 || count > quantity) {
            throw new IllegalArgumentException("累计退款数量超出商品件数");
        }
        Long reduction = proportion(fullReductionAmount, count);
        Long coupon = proportion(couponAmount, count);
        long promotion = reduction == null ? proportion(promotionAmount, count) : reduction + coupon;
        return new RefundShare(count, proportion(payAmount, count), promotion, reduction, coupon,
                proportion((long) pointsUsed, count).intValue(), proportion(pointsAmount, count),
                earnedPoints == null ? null : proportion(earnedPoints.longValue(), count).intValue());
    }

    RefundShare minus(RefundShare previous) {
        if ((fullReductionAmount == null) != (previous.fullReductionAmount == null)
                || (earnedPoints == null) != (previous.earnedPoints == null)) {
            throw new IllegalArgumentException("退款历史的优惠或赠分分项与快照不一致");
        }
        return new RefundShare(quantity - previous.quantity, payAmount - previous.payAmount,
                promotionAmount - previous.promotionAmount,
                fullReductionAmount == null ? null : fullReductionAmount - previous.fullReductionAmount,
                couponAmount == null ? null : couponAmount - previous.couponAmount,
                pointsUsed - previous.pointsUsed, pointsAmount - previous.pointsAmount,
                earnedPoints == null ? null : earnedPoints - previous.earnedPoints);
    }

    private Long proportion(Long total, int count) {
        return total == null ? null : BigInteger.valueOf(total).multiply(BigInteger.valueOf(count))
                .divide(BigInteger.valueOf(quantity)).longValueExact();
    }
}
