package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.order.model.AfterSale;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class RefundEarnedPointsCalculatorTest {

    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 12, 18, 10, 0);

    @Test
    void singleFullRefundRevokesAllOriginalEarnedPoints() {
        AfterSale sale = sale(101L, BASE_TIME, 1000L);
        assertThat(RefundEarnedPointsCalculator.revokePoints(10, 1000L, List.of(sale), 101L)).isEqualTo(10);
    }

    @Test
    void partialRefundsConserveRemainderAcrossCumulativeProportions() {
        AfterSale first = sale(101L, BASE_TIME, 333L);
        AfterSale second = sale(102L, BASE_TIME.plusMinutes(1), 333L);
        AfterSale third = sale(103L, BASE_TIME.plusMinutes(2), 334L);
        List<AfterSale> all = List.of(third, first, second);

        int r1 = RefundEarnedPointsCalculator.revokePoints(10, 1000L, all, 101L);
        int r2 = RefundEarnedPointsCalculator.revokePoints(10, 1000L, all, 102L);
        int r3 = RefundEarnedPointsCalculator.revokePoints(10, 1000L, all, 103L);

        assertThat(List.of(r1, r2, r3)).containsExactly(3, 3, 4);
        assertThat(r1 + r2 + r3).isEqualTo(10);
    }

    @Test
    void equalRefundedAtSortsDeterministicallyByIdAscending() {
        // payAmount = 300, original = 2: cumulative floors at 100/200/300 are 0 / 1 / 2 => increments 0 / 1 / 1.
        AfterSale s1 = sale(10L, BASE_TIME, 100L);
        AfterSale s2 = sale(20L, BASE_TIME, 100L);
        AfterSale s3 = sale(30L, BASE_TIME, 100L);
        List<AfterSale> unsorted = List.of(s3, s1, s2);

        assertThat(RefundEarnedPointsCalculator.revokePoints(2, 300L, unsorted, 10L)).isZero();
        assertThat(RefundEarnedPointsCalculator.revokePoints(2, 300L, unsorted, 20L)).isOne();
        assertThat(RefundEarnedPointsCalculator.revokePoints(2, 300L, unsorted, 30L)).isOne();
    }

    @Test
    void zeroCashLineReturnsZero() {
        AfterSale cash = sale(1L, BASE_TIME, 500L);
        AfterSale zero = sale(2L, BASE_TIME.plusMinutes(1), 0L);

        assertThat(RefundEarnedPointsCalculator.revokePoints(10, 1000L, List.of(cash, zero), 2L)).isZero();
        assertThat(RefundEarnedPointsCalculator.revokePoints(10, 1000L, List.of(cash, zero), 1L)).isEqualTo(5);
    }

    @Test
    void largeAmountsAndMaxIntPointsDoNotOverflowAndConserveRemainder() {
        long payAmount = Long.MAX_VALUE;
        int original = Integer.MAX_VALUE;
        long part1 = 3_000_000_000_000_000_000L;
        long part2 = 3_000_000_000_000_000_000L;
        long part3 = payAmount - part1 - part2;
        List<AfterSale> sales = List.of(
                sale(1L, BASE_TIME, part1),
                sale(2L, BASE_TIME.plusSeconds(1), part2),
                sale(3L, BASE_TIME.plusSeconds(2), part3));

        int r1 = RefundEarnedPointsCalculator.revokePoints(original, payAmount, sales, 1L);
        int r2 = RefundEarnedPointsCalculator.revokePoints(original, payAmount, sales, 2L);
        int r3 = RefundEarnedPointsCalculator.revokePoints(original, payAmount, sales, 3L);

        assertThat(r1).isPositive();
        assertThat(r2).isPositive();
        assertThat(r3).isPositive();
        assertThat((long) r1 + r2 + r3).isEqualTo(original);
    }

    @Test
    void rejectsInvalidInputsAndExcessRefundTotals() {
        AfterSale valid = sale(1L, BASE_TIME, 500L);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(-1, 1000L, List.of(valid), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(10, 0L, List.of(valid), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(10, 1000L, List.of(), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(10, 1000L, List.of(valid), 999L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(
                10, 1000L, List.of(sale(1L, BASE_TIME, 500L), sale(1L, BASE_TIME, 200L)), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(
                10, 1000L, List.of(sale(1L, null, 500L)), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(
                10, 1000L, List.of(sale(1L, BASE_TIME, -1L)), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(
                10, 1000L, List.of(sale(1L, BASE_TIME, 600L), sale(2L, BASE_TIME, 401L)), 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundEarnedPointsCalculator.revokePoints(
                10, Long.MAX_VALUE, List.of(sale(1L, BASE_TIME, Long.MAX_VALUE), sale(2L, BASE_TIME, 1L)), 1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AfterSale sale(long id, LocalDateTime refundedAt, long amount) {
        AfterSale sale = new AfterSale();
        sale.setId(id);
        sale.setRefundedAt(refundedAt);
        sale.setRefundAmount(amount);
        return sale;
    }
}
