package com.chainstore.order.service.impl;

import static com.chainstore.order.service.impl.RefundAllocationCalculator.calculate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class RefundAllocationCalculatorTest {

    private static final RefundShare ITEM = new RefundShare(3, 100L, 13L, null, null, 17, 7L, null);
    private static final RefundShare ZERO = new RefundShare(1, 0L, 1L, null, null, 3, 2L, null);
    private static final RefundShare NONE = ITEM.cumulative(0);
    private static final RefundItem FIRST = new RefundItem(1L, 11L, ITEM, NONE, NONE);
    private static final RefundItem SECOND = new RefundItem(1L, 12L, ZERO, NONE, NONE);
    private static final RefundLimit PAYMENT = new RefundLimit(2L, 120L, 0L, 0L);
    private static final RefundRequestLine ONE = new RefundRequestLine(11L, 1);
    private static final RefundRequestLine THREE = new RefundRequestLine(11L, 3);
    private static final RefundRequestLine FREE = new RefundRequestLine(12L, 1);

    @Test
    void settlesOnlyWhenAllQuantitiesIncludingZeroCashLinesAreReturned() {
        RefundShop snapshot = shop(0, 0, FIRST, SECOND);
        assertThat(calculate(snapshot, PAYMENT, List.of(THREE)).refundAmount()).isEqualTo(100);
        RefundAllocation partial = calculate(snapshot, PAYMENT, List.of(FREE));
        assertThat(partial.refundAmount()).isZero();
        assertThat(partial.freightAmount()).isZero();
        assertThat(partial.items()).containsEntry(12L, ZERO);
        RefundAllocation all = calculate(snapshot, PAYMENT, List.of(FREE, THREE));
        assertThat(all.freightAmount()).isEqualTo(20);
        assertThat(all.refundAmount()).isEqualTo(120);
        assertThat(all.items()).containsEntry(11L, ITEM).containsEntry(12L, ZERO);
        assertThat(calculate(snapshot, PAYMENT, List.of(THREE, FREE))).isEqualTo(all);
    }

    @Test
    void subtractsActualHistoryWithoutInventingMissingPromotionDetails() {
        RefundShare actual = new RefundShare(1, 32L, 4L, null, null, 5, 2L, null);
        RefundShop snapshot = shop(32, 0, new RefundItem(1L, 11L, ITEM, actual, NONE), SECOND);
        RefundLimit payment = new RefundLimit(2L, 120L, 32L, 0L);
        RefundAllocation allocation = calculate(snapshot, payment, List.of(ONE));
        assertThat(allocation.items()).containsEntry(11L, new RefundShare(1, 34L, 4L, null, null, 6, 2L, null));
        assertThat(allocation.refundAmount()).isEqualTo(34);
        assertThat(calculate(snapshot, payment, List.of(new RefundRequestLine(11L, 2), FREE))
                .refundAmount()).isEqualTo(88);
    }

    @Test
    void pendingItemsBlockOnlyTheirOwnClaimsAndNeverCountAsSuccessfulForFreight() {
        RefundItem busy = new RefundItem(1L, 11L, ITEM, ITEM.cumulative(1), ITEM.cumulative(2).minus(ITEM.cumulative(1)));
        RefundShop snapshot = shop(33, 33, busy, SECOND);
        RefundLimit payment = new RefundLimit(2L, 120L, 33L, 33L);
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, payment, List.of(ONE)));
        assertThat(calculate(snapshot, payment, List.of(FREE)).refundAmount()).isZero();
        RefundShop pendingFree = shop(0, 0, FIRST, new RefundItem(1L, 12L, ZERO, NONE, ZERO));
        assertThat(calculate(pendingFree, PAYMENT, List.of(THREE)).freightAmount()).isZero();
        RefundShop returnedFree = shop(0, 0, FIRST, new RefundItem(1L, 12L, ZERO, ZERO, NONE));
        assertThat(calculate(returnedFree, PAYMENT, List.of(THREE)).freightAmount()).isEqualTo(20);
    }

    @Test
    void neverAddsPreviouslyRefundedOrReservedFreightAgain() {
        for (long successful : List.of(0L, 20L)) {
            long pending = 20 - successful;
            RefundShop snapshot = new RefundShop(new RefundLimit(1L, 120L, successful, pending),
                    2L, 4, 20L, successful, pending, List.of(FIRST, SECOND));
            RefundAllocation result = calculate(snapshot, new RefundLimit(2L, 120L, successful, pending),
                    List.of(THREE, FREE));
            assertThat(result.refundAmount()).isEqualTo(100);
            assertThat(result.freightAmount()).isZero();
        }
    }

    @Test
    void checksBothCashLimitsIncludingFreightAndRejectsIncompleteSnapshots() {
        RefundShop snapshot = shop(0, 0, FIRST, SECOND);
        List<RefundRequestLine> request = List.of(THREE, FREE);
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot,
                new RefundLimit(2L, 130L, 6L, 5L), request));
        assertThat(calculate(snapshot, new RefundLimit(2L, 130L, 6L, 4L), request).refundAmount()).isEqualTo(120);
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(shop(1, 1, FIRST, SECOND), PAYMENT, request));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(shop(0, 0, FIRST), PAYMENT, request));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(shop(0, 0, FIRST, SECOND, SECOND), PAYMENT, request));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundLimit(1L, Long.MAX_VALUE, Long.MAX_VALUE, 1L));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundLimit(1L, 120L, -1L, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundShop(snapshot.shop(), 2L, 4,
                20L, 20L, 20L, snapshot.items()));
    }

    @Test
    void rejectsMissingDuplicateForeignAndExcessiveLines() {
        RefundShop snapshot = shop(0, 0, FIRST, SECOND);
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, PAYMENT, null));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, PAYMENT, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, PAYMENT, Collections.singletonList(null)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, PAYMENT, List.of(ONE, ONE)));
        for (RefundRequestLine invalid : List.of(new RefundRequestLine(null, 1), new RefundRequestLine(11L, null),
                new RefundRequestLine(99L, 1), new RefundRequestLine(11L, 0), new RefundRequestLine(11L, -1),
                new RefundRequestLine(11L, 4))) {
            assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot, PAYMENT, List.of(invalid)));
        }
        RefundItem foreign = new RefundItem(3L, 12L, ZERO, NONE, NONE);
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(shop(0, 0, FIRST, foreign), PAYMENT, List.of(FREE)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(snapshot,
                new RefundLimit(3L, 120L, 0L, 0L), List.of(ONE)));
    }

    private static RefundShop shop(long refunded, long pending, RefundItem... items) {
        return new RefundShop(new RefundLimit(1L, 120L, refunded, pending), 2L, 4, 20L, 0L, 0L, List.of(items));
    }
}
