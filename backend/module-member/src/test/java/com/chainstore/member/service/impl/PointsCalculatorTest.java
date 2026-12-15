package com.chainstore.member.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.member.api.dto.PointsQuoteDTO;
import org.junit.jupiter.api.Test;

class PointsCalculatorTest {

    @Test
    void deductionIsCappedByTheRatioOfThePayableAmount() {
        // 应付 33.33 元，最多抵 50% = 16.665 元 → 向下取整 1666 分；100 积分抵 1 元 → 1666 积分
        assertThat(PointsCalculator.quote(5000, 3333, 5000, 100, 50)).isEqualTo(new PointsQuoteDTO(1666, 1666));
    }

    @Test
    void deductionIsCappedByTheBalanceAndTheRequestedPoints() {
        assertThat(PointsCalculator.quote(50, 10_000, 1000, 100, 50)).isEqualTo(new PointsQuoteDTO(50, 50));
        assertThat(PointsCalculator.quote(5000, 10_000, 300, 100, 50)).isEqualTo(new PointsQuoteDTO(300, 300));
        assertThat(PointsCalculator.quote(5000, 10_000, Integer.MAX_VALUE, 100, 50)).isEqualTo(new PointsQuoteDTO(5000, 5000));
    }

    @Test
    void amountIsRoundedDownToTheCentAndOnlyTheNeededPointsAreUsed() {
        // 150 积分抵 1 元：1000 积分 = 6.666 元 → 666 分；666 分只需要 ceil(666 × 1.5) = 999 积分
        assertThat(PointsCalculator.quote(1000, 100_000, 1000, 150, 100)).isEqualTo(new PointsQuoteDTO(999, 666));
        // 1 积分不够抵 1 分
        assertThat(PointsCalculator.quote(1, 100_000, 1, 150, 100)).isEqualTo(new PointsQuoteDTO(0, 0));
        // 3 积分抵 2 分（2 分只需 3 积分）
        assertThat(PointsCalculator.quote(3, 100_000, 3, 150, 100)).isEqualTo(new PointsQuoteDTO(3, 2));
    }

    @Test
    void nothingIsDeductedWhenAnyInputIsZero() {
        assertThat(PointsCalculator.quote(0, 10_000, 100, 100, 50)).isEqualTo(new PointsQuoteDTO(0, 0));
        assertThat(PointsCalculator.quote(100, 0, 100, 100, 50)).isEqualTo(new PointsQuoteDTO(0, 0));
        assertThat(PointsCalculator.quote(100, 10_000, 0, 100, 50)).isEqualTo(new PointsQuoteDTO(0, 0));
        assertThat(PointsCalculator.quote(100, 10_000, 100, 100, 0)).isEqualTo(new PointsQuoteDTO(0, 0));
        // 1 分应付、比例 50% → 最多抵 0 分
        assertThat(PointsCalculator.quote(100, 1, 100, 100, 50)).isEqualTo(new PointsQuoteDTO(0, 0));
    }

    @Test
    void ratioAbove100IsTreatedAs100AndHugeAmountsDoNotOverflow() {
        assertThat(PointsCalculator.quote(Integer.MAX_VALUE, 500, Integer.MAX_VALUE, 1, 200)).isEqualTo(new PointsQuoteDTO(5, 500));
        PointsQuoteDTO huge = PointsCalculator.quote(Integer.MAX_VALUE, Long.MAX_VALUE, Integer.MAX_VALUE, 1, 50);
        assertThat(huge.getUsablePoints()).isLessThanOrEqualTo(Integer.MAX_VALUE).isPositive();
        assertThat(huge.getDeductAmount()).isEqualTo(Integer.MAX_VALUE * 100L);
    }

    @Test
    void earnedPointsAreRoundedDown() {
        assertThat(PointsCalculator.earnedPoints(12_345, 1)).isEqualTo(123);
        assertThat(PointsCalculator.earnedPoints(12_345, 3)).isEqualTo(370);
        assertThat(PointsCalculator.earnedPoints(99, 1)).isZero();
        assertThat(PointsCalculator.earnedPoints(0, 1)).isZero();
        assertThat(PointsCalculator.earnedPoints(10_000, 0)).isZero();
        assertThat(PointsCalculator.earnedPoints(Long.MAX_VALUE, 1000)).isEqualTo(Integer.MAX_VALUE);
    }
}
