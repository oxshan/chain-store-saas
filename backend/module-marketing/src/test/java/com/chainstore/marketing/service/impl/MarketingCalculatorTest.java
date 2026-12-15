package com.chainstore.marketing.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.marketing.bo.FullReductionTierBO;
import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.ScopeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MarketingCalculatorTest {

    @Test
    void matchHighestTierPicksHighestQualifyingThreshold() {
        List<FullReductionTierBO> tiers = List.of(
                new FullReductionTierBO(10000, 1000),
                new FullReductionTierBO(20000, 2500),
                new FullReductionTierBO(30000, 5000));

        assertThat(MarketingCalculator.matchHighestTier(9999, tiers)).isEmpty();
        assertThat(MarketingCalculator.matchHighestTier(10000, tiers))
                .isPresent().get().extracting(FullReductionTierBO::getReduce).isEqualTo(1000L);
        assertThat(MarketingCalculator.matchHighestTier(25000, tiers))
                .isPresent().get().extracting(FullReductionTierBO::getReduce).isEqualTo(2500L);
        assertThat(MarketingCalculator.matchHighestTier(50000, tiers))
                .isPresent().get().extracting(FullReductionTierBO::getReduce).isEqualTo(5000L);
    }

    @Test
    void calculateCouponDiscountHandlesAmountOffAndDiscountWithCapAndFloorRounding() {
        // 满减券：满 10000 减 2000
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.AMOUNT_OFF, 9999, 10000, 2000L, null, null)).isZero();
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.AMOUNT_OFF, 10000, 10000, 2000L, null, null)).isEqualTo(2000L);
        // 无门槛券面额大于小计，封顶为小计
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.AMOUNT_OFF, 1500, 0, 2000L, null, null)).isEqualTo(1500L);

        // 折扣券：85 折（8.5 折），折后额 floor(999 * 85 / 100) = floor(849.15) = 849，抵扣 999 - 849 = 150
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.DISCOUNT, 999, 0, null, 85, null)).isEqualTo(150L);
        // 折扣券带封顶：小计 10000，80 折应减 2000，封顶 1000 → 1000
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.DISCOUNT, 10000, 5000, null, 80, 1000L)).isEqualTo(1000L);
        // 未达门槛返回 0
        assertThat(MarketingCalculator.calculateCouponDiscount(
                CouponType.DISCOUNT, 4999, 5000, null, 80, 1000L)).isZero();
    }

    @Test
    void allocateProportionallyAbsorbsRemainderInLastPositiveItem() {
        // 3 个相同金额 1000 分，分摊 100 分：前两行 33、33，最后一行兜底 34，总和 100
        long[] alloc = MarketingCalculator.allocateProportionally(new long[]{1000, 1000, 1000}, 100);
        assertThat(alloc).containsExactly(33, 33, 34);

        // 含 0 元行在末尾：最后一个正金额行（index 1）兜底尾差
        long[] withZero = MarketingCalculator.allocateProportionally(new long[]{1000, 2000, 0}, 100);
        assertThat(withZero).containsExactly(33, 67, 0);

        // 0 优惠
        assertThat(MarketingCalculator.allocateProportionally(new long[]{1000, 2000}, 0))
                .containsExactly(0, 0);
    }

    @Test
    void fullReductionConflictChecksTimeStoreAndProductOverlap() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 10, 0, 0);
        LocalDateTime t3 = LocalDateTime.of(2026, 12, 5, 0, 0);
        LocalDateTime t4 = LocalDateTime.of(2026, 12, 15, 0, 0);

        // 时间、门店、商品全重叠 → 冲突
        assertThat(MarketingCalculator.hasFullReductionConflict(
                t1, t2, ScopeType.ALL, Set.of(), ScopeType.SPECIFIED, Set.of(101L, 102L),
                t3, t4, ScopeType.SPECIFIED, Set.of(1L), ScopeType.SPECIFIED, Set.of(102L, 103L)))
                .isTrue();

        // 时间首尾相接（不重叠）→ 不冲突
        assertThat(MarketingCalculator.hasFullReductionConflict(
                t1, t2, ScopeType.ALL, Set.of(), ScopeType.ALL, Set.of(),
                t2, t4, ScopeType.ALL, Set.of(), ScopeType.ALL, Set.of()))
                .isFalse();

        // 门店不重叠 → 不冲突
        assertThat(MarketingCalculator.hasFullReductionConflict(
                t1, t2, ScopeType.SPECIFIED, Set.of(1L), ScopeType.ALL, Set.of(),
                t3, t4, ScopeType.SPECIFIED, Set.of(2L), ScopeType.ALL, Set.of()))
                .isFalse();

        // 商品不重叠 → 不冲突
        assertThat(MarketingCalculator.hasFullReductionConflict(
                t1, t2, ScopeType.ALL, Set.of(), ScopeType.SPECIFIED, Set.of(101L),
                t3, t4, ScopeType.ALL, Set.of(), ScopeType.SPECIFIED, Set.of(102L)))
                .isFalse();
    }
}
