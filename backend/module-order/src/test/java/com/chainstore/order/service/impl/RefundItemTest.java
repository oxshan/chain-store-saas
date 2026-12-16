package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class RefundItemTest {

    private static final RefundShare ORIGINAL = new RefundShare(3, 100L, 13L, 8L, 5L, 17, 7L, 2);
    private static final RefundShare NONE = ORIGINAL.cumulative(0);
    private static final RefundShare FIRST = new RefundShare(1, 33L, 3L, 2L, 1L, 5, 2L, 0);

    @Test
    void allocatesEachSnapshotIndependentlyAndSettlesRemaindersOnce() {
        assertThat(new RefundItem(1L, 2L, ORIGINAL, NONE, NONE).allocate(1)).isEqualTo(FIRST);
        RefundItem second = new RefundItem(1L, 2L, ORIGINAL, FIRST, NONE);
        assertThat(second.allocate(1)).isEqualTo(new RefundShare(1, 33L, 5L, 3L, 2L, 6, 2L, 1));
        assertThat(second.allocate(2)).isEqualTo(new RefundShare(2, 67L, 10L, 6L, 4L, 12, 5L, 2));
        RefundShare two = new RefundShare(2, 66L, 8L, 5L, 3L, 11, 4L, 1);
        assertThat(new RefundItem(1L, 2L, ORIGINAL, two, NONE).allocate(1))
                .isEqualTo(new RefundShare(1, 34L, 5L, 3L, 2L, 6, 3L, 1));
    }

    @Test
    void keepsUnknownBreakdownAbsentAndUsesActualCash() {
        RefundShare snapshot = new RefundShare(3, 100L, 13L, null, null, 17, 7L, null);
        assertThat(snapshot.cumulative(1)).isEqualTo(new RefundShare(1, 33L, 4L, null, null, 5, 2L, null));
        assertThat(snapshot.cumulative(3)).isEqualTo(snapshot);
    }

    @Test
    void rejectsConcurrentClaimsAndInconsistentHistory() {
        RefundItem busy = new RefundItem(1L, 2L, ORIGINAL, NONE, FIRST);
        assertThatIllegalArgumentException().isThrownBy(() -> busy.allocate(1));
        RefundShare excess = new RefundShare(1, 68L, 3L, 2L, 1L, 5, 2L, 0);
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundItem(1L, 2L, ORIGINAL, FIRST, excess));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundItem(1L, 2L, ORIGINAL, ORIGINAL, FIRST));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundItem(1L, 2L, ORIGINAL, FIRST, NONE)
                .allocate(Integer.MAX_VALUE));
    }

    @Test
    void conservesEveryComponentForAllTwoCutPartitionsIncludingSubCentShares() {
        RefundShare original = new RefundShare(9, 2L, 19L, 4L, 15L, 2, 6L, 1);
        RefundShare empty = original.cumulative(0);
        for (int first = 1; first < 8; first++) {
            for (int second = first + 1; second < 9; second++) {
                RefundShare start = new RefundItem(1L, 2L, original, empty, empty).allocate(first);
                RefundShare middle = new RefundItem(1L, 2L, original, start, empty).allocate(second - first);
                RefundShare end = new RefundItem(1L, 2L, original, original.cumulative(second), empty)
                        .allocate(9 - second);
                assertThat(start.payAmount() + middle.payAmount() + end.payAmount()).isEqualTo(2);
                assertThat(start.fullReductionAmount() + middle.fullReductionAmount() + end.fullReductionAmount())
                        .isEqualTo(4);
                assertThat(start.couponAmount() + middle.couponAmount() + end.couponAmount()).isEqualTo(15);
                assertThat(start.pointsUsed() + middle.pointsUsed() + end.pointsUsed()).isEqualTo(2);
                assertThat(start.pointsAmount() + middle.pointsAmount() + end.pointsAmount()).isEqualTo(6);
                assertThat(start.earnedPoints() + middle.earnedPoints() + end.earnedPoints()).isEqualTo(1);
            }
        }
    }

    @Test
    void rejectsInvalidSnapshotsAndBalancesWithoutQuantities() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundShare(1, -1L, 0L, null, null, 0, 0L, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundShare(1, 0L, 1L, 1L, 1L, 0, 0L, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundShare(1, 0L, 1L, 1L, null, 0, 0L, null));
        RefundShare orphan = new RefundShare(0, 1L, 0L, 0L, 0L, 0, 0L, 0);
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundItem(1L, 2L, ORIGINAL, NONE, orphan));
        assertThatIllegalArgumentException().isThrownBy(() -> new RefundItem(1L, 2L, ORIGINAL, ORIGINAL.minus(orphan), NONE));
    }

    @Test
    void avoidsOverflowInIntermediateProducts() {
        RefundShare maximum = new RefundShare(Integer.MAX_VALUE, Long.MAX_VALUE, 0L, null, null,
                Integer.MAX_VALUE, 0L, null);
        assertThat(maximum.cumulative(Integer.MAX_VALUE - 1).payAmount()).isEqualTo(Long.MAX_VALUE - 4294967299L);
        assertThat(maximum.cumulative(Integer.MAX_VALUE)).isEqualTo(maximum);
    }
}
