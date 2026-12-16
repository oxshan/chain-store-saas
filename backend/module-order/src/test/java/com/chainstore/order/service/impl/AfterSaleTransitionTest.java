package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleEvent.APPROVE;
import static com.chainstore.order.enums.AfterSaleEvent.CONFIRM_RECEIPT;
import static com.chainstore.order.enums.AfterSaleEvent.REFUND_FAILED;
import static com.chainstore.order.enums.AfterSaleEvent.REFUND_PROCESSING;
import static com.chainstore.order.enums.AfterSaleEvent.REFUND_SUCCESS;
import static com.chainstore.order.enums.AfterSaleEvent.REJECT;
import static com.chainstore.order.enums.AfterSaleEvent.REJECT_RECEIPT;
import static com.chainstore.order.enums.AfterSaleEvent.RETURN_SHIPMENT;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_RECEIVE;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_RETURN;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_REVIEW;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleStatus.REJECTED;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static com.chainstore.order.service.impl.AfterSaleTransition.advance;
import static com.chainstore.order.service.impl.AfterSaleTransition.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.chainstore.common.error.BizException;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AfterSaleTransitionTest {

    @Test
    void unfulfilledRefundSkipsReview() {
        assertThat(start(REFUND_ONLY)).isEqualTo(new AfterSaleTransition(REFUNDING, true));
    }

    @Test
    void onlyConfirmedReturnInitiatesRefund() {
        assertThat(start(RETURN_REFUND)).isEqualTo(new AfterSaleTransition(PENDING_REVIEW, false));
        assertThat(advance(RETURN_REFUND, PENDING_REVIEW, APPROVE))
                .isEqualTo(new AfterSaleTransition(PENDING_RETURN, false));
        assertThat(advance(RETURN_REFUND, PENDING_RETURN, RETURN_SHIPMENT))
                .isEqualTo(new AfterSaleTransition(PENDING_RECEIVE, false));
        assertThat(advance(RETURN_REFUND, PENDING_RECEIVE, CONFIRM_RECEIPT))
                .isEqualTo(new AfterSaleTransition(REFUNDING, true));
    }

    @Test
    void rejectionNeverInitiatesRefund() {
        assertThat(advance(RETURN_REFUND, PENDING_REVIEW, REJECT))
                .isEqualTo(new AfterSaleTransition(REJECTED, false));
        assertThat(advance(RETURN_REFUND, PENDING_RECEIVE, REJECT_RECEIPT))
                .isEqualTo(new AfterSaleTransition(REJECTED, false));
    }

    @ParameterizedTest
    @EnumSource(AfterSaleType.class)
    void refundResultsNeverReinitiateOrReverseSuccess(AfterSaleType type) {
        AfterSaleTransition pending = new AfterSaleTransition(REFUNDING, false);
        assertThat(advance(type, REFUNDING, REFUND_PROCESSING)).isEqualTo(pending);
        assertThat(advance(type, REFUNDING, REFUND_FAILED)).isEqualTo(pending);
        AfterSaleTransition success = new AfterSaleTransition(REFUNDED, false);
        assertThat(advance(type, REFUNDING, REFUND_SUCCESS)).isEqualTo(success);
        assertThat(advance(type, REFUNDED, REFUND_SUCCESS)).isEqualTo(success);
        assertThat(advance(type, REFUNDED, REFUND_FAILED)).isEqualTo(success);
        assertThat(advance(type, REFUNDED, REFUND_PROCESSING)).isEqualTo(success);
    }

    @ParameterizedTest
    @EnumSource(AfterSaleType.class)
    void blocksSkippedStepsRepeatedActionsAndTerminalChanges(AfterSaleType type) {
        for (AfterSaleStatus status : AfterSaleStatus.values()) {
            Set<AfterSaleEvent> allowed = switch (status) {
                case PENDING_REVIEW -> type == RETURN_REFUND ? Set.of(APPROVE, REJECT) : Set.of();
                case PENDING_RETURN -> type == RETURN_REFUND ? Set.of(RETURN_SHIPMENT) : Set.of();
                case PENDING_RECEIVE -> type == RETURN_REFUND ? Set.of(CONFIRM_RECEIPT, REJECT_RECEIPT) : Set.of();
                case REFUNDING, REFUNDED -> Set.of(REFUND_PROCESSING, REFUND_FAILED, REFUND_SUCCESS);
                case REJECTED, CANCELLED -> Set.of();
            };
            for (AfterSaleEvent event : AfterSaleEvent.values()) {
                if (!allowed.contains(event)) {
                    assertConflict(type, status, event);
                }
            }
        }
    }

    @Test
    void missingInputsCannotStartOrAdvanceAnApplication() {
        assertThatExceptionOfType(BizException.class).isThrownBy(() -> start(null))
                .extracting(BizException::errorCode).isEqualTo(ORDER_STATUS_CONFLICT);
        assertConflict(null, REFUNDING, REFUND_SUCCESS);
        assertConflict(RETURN_REFUND, null, APPROVE);
        assertConflict(REFUND_ONLY, REFUNDING, null);
    }

    private static void assertConflict(AfterSaleType type, AfterSaleStatus status, AfterSaleEvent event) {
        assertThatExceptionOfType(BizException.class).as("%s %s %s", type, status, event)
                .isThrownBy(() -> advance(type, status, event))
                .extracting(BizException::errorCode).isEqualTo(ORDER_STATUS_CONFLICT);
    }
}
