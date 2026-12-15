package com.chainstore.marketing.service.impl;

import com.chainstore.marketing.bo.FullReductionTierBO;
import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.ScopeType;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 营销纯计算与规则判定（满减阶梯、券抵扣、按金额比例分摊含尾差兜底、满减互斥判定）。
 * 无 IO 依赖，便于单元测试。
 */
final class MarketingCalculator {

    private MarketingCalculator() {
    }

    /** 找出满足 {@code subtotal >= tier.threshold} 的最高门槛阶梯。 */
    static Optional<FullReductionTierBO> matchHighestTier(long subtotal, List<FullReductionTierBO> tiers) {
        if (subtotal <= 0 || tiers == null || tiers.isEmpty()) {
            return Optional.empty();
        }
        return tiers.stream()
                .filter(t -> subtotal >= t.getThreshold())
                .max(Comparator.comparingLong(FullReductionTierBO::getThreshold));
    }

    /** 计算满减实际减额（不超过该组商品小计）。 */
    static long calculateFullReductionAmount(long groupSubtotal, FullReductionTierBO hitTier) {
        if (groupSubtotal <= 0 || hitTier == null) {
            return 0L;
        }
        return Math.min(hitTier.getReduce(), groupSubtotal);
    }

    /**
     * 计算优惠券抵扣额（单位分，向下取整到分，不超过适用商品小计）。
     *
     * <ul>
     *   <li>{@code AMOUNT_OFF}：{@code min(discountAmount, applicableSubtotal)}</li>
     *   <li>{@code DISCOUNT}：折后额 = {@code floor(applicableSubtotal * discountRate / 100)}，
     *       抵扣额 = {@code applicableSubtotal - discounted}，若有 {@code maxDiscountAmount} 则封顶。</li>
     * </ul>
     */
    static long calculateCouponDiscount(
            CouponType type,
            long applicableSubtotal,
            long thresholdAmount,
            Long discountAmount,
            Integer discountRate,
            Long maxDiscountAmount) {
        if (applicableSubtotal <= 0 || applicableSubtotal < thresholdAmount) {
            return 0L;
        }
        long discount;
        if (type == CouponType.AMOUNT_OFF) {
            long face = discountAmount == null ? 0L : discountAmount;
            discount = Math.min(face, applicableSubtotal);
        } else {
            int rate = discountRate == null ? 100 : discountRate;
            long discounted = Math.multiplyExact(applicableSubtotal, rate) / 100L;
            discount = applicableSubtotal - discounted;
            if (maxDiscountAmount != null && maxDiscountAmount > 0) {
                discount = Math.min(discount, maxDiscountAmount);
            }
        }
        return Math.max(0L, Math.min(discount, applicableSubtotal));
    }

    /**
     * 按金额比例将 {@code totalDiscount} 分摊到 {@code lineAmounts} 中，最后一行正金额兜底尾差，
     * 保证各行分摊之和严格等于 {@code totalDiscount} 且每行不超过自身金额。
     *
     * @param lineAmounts   参与分摊的各行金额（与返回数组一一对应，金额为 0 的行分摊 0）
     * @param totalDiscount 待分摊总优惠额（须 {@code 0 <= totalDiscount <= sum(lineAmounts)}）
     */
    static long[] allocateProportionally(long[] lineAmounts, long totalDiscount) {
        long[] result = new long[lineAmounts.length];
        if (totalDiscount <= 0 || lineAmounts.length == 0) {
            return result;
        }
        long total = 0L;
        int lastPositiveIdx = -1;
        for (int i = 0; i < lineAmounts.length; i++) {
            if (lineAmounts[i] > 0) {
                total = Math.addExact(total, lineAmounts[i]);
                lastPositiveIdx = i;
            }
        }
        if (total <= 0 || lastPositiveIdx < 0) {
            return result;
        }
        long effectiveDiscount = Math.min(totalDiscount, total);
        long allocated = 0L;
        for (int i = 0; i < lineAmounts.length; i++) {
            if (lineAmounts[i] <= 0) {
                result[i] = 0L;
            } else if (i == lastPositiveIdx) {
                result[i] = effectiveDiscount - allocated;
            } else {
                long share = (effectiveDiscount * lineAmounts[i]) / total;
                result[i] = share;
                allocated += share;
            }
        }
        return result;
    }

    /** 判断两个满减活动是否存在「时间重叠 且 门店范围重叠 且 商品范围重叠」的互斥冲突。 */
    static boolean hasFullReductionConflict(
            LocalDateTime startA, LocalDateTime endA,
            ScopeType storeScopeA, Set<Long> storeIdsA,
            ScopeType productScopeA, Set<Long> productIdsA,
            LocalDateTime startB, LocalDateTime endB,
            ScopeType storeScopeB, Set<Long> storeIdsB,
            ScopeType productScopeB, Set<Long> productIdsB) {
        boolean timeOverlaps = startA.isBefore(endB) && startB.isBefore(endA);
        if (!timeOverlaps) {
            return false;
        }
        boolean storeOverlaps = scopeOverlaps(storeScopeA, storeIdsA, storeScopeB, storeIdsB);
        if (!storeOverlaps) {
            return false;
        }
        return scopeOverlaps(productScopeA, productIdsA, productScopeB, productIdsB);
    }

    static boolean scopeOverlaps(ScopeType scopeA, Set<Long> idsA, ScopeType scopeB, Set<Long> idsB) {
        if (scopeA == ScopeType.ALL || scopeB == ScopeType.ALL) {
            return true;
        }
        return !Collections.disjoint(idsA, idsB);
    }
}
