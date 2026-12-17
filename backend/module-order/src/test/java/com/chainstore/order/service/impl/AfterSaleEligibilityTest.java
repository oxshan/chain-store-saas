package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.INVALID_QUANTITY;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleAvailabilityBO;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AfterSaleEligibilityTest {

    private final Map<Long, AfterSaleAvailabilityBO> available = Map.of(
            1L, new AfterSaleAvailabilityBO(2, 1, false, false),
            2L, new AfterSaleAvailabilityBO(0, 2, false, false));

    @Test
    void selectionIsUniquePositiveAndBoundedByEachRequestedType() {
        var first = new AfterSaleSelectionBO(1L, 1);
        var second = new AfterSaleSelectionBO(2L, 2);
        AfterSaleEligibility.validate(available, RETURN_REFUND, List.of(first, second));
        AfterSaleEligibility.validate(available, REFUND_ONLY, List.of(new AfterSaleSelectionBO(1L, 2)));
        invalid(REFUND_ONLY, List.of(first, first), ORDER_STATUS_CONFLICT);
        invalid(RETURN_REFUND, List.of(first, second, first), ORDER_STATUS_CONFLICT);
        invalid(REFUND_ONLY, List.of(first, second), ORDER_STATUS_CONFLICT);
        invalid(RETURN_REFUND, List.of(new AfterSaleSelectionBO(1L, 2)), ORDER_STATUS_CONFLICT);
        invalid(REFUND_ONLY, List.of(new AfterSaleSelectionBO(1L, Integer.MAX_VALUE)), ORDER_STATUS_CONFLICT);
        invalid(REFUND_ONLY, List.of(first, new AfterSaleSelectionBO(3L, 1)), ORDER_NOT_FOUND);
        invalid(REFUND_ONLY, List.of(new AfterSaleSelectionBO(null, 1)), ORDER_NOT_FOUND);
        invalid(REFUND_ONLY, Collections.singletonList(null), ORDER_NOT_FOUND);
        invalid(null, List.of(first), ORDER_STATUS_CONFLICT);
        invalid(REFUND_ONLY, null, ORDER_STATUS_CONFLICT);
        invalid(RETURN_REFUND, List.of(), ORDER_STATUS_CONFLICT);
        for (Integer quantity : new Integer[]{null, -1, 0}) {
            invalid(REFUND_ONLY, List.of(new AfterSaleSelectionBO(1L, quantity)), INVALID_QUANTITY);
        }
    }

    @Test
    void bothTypesAreBlockedWhileEitherHasPendingQuantity() {
        var progress = new AfterSaleProgressBO(2, 0, 0, 1, 0, 0);
        var refund = AfterSaleEligibility.availability(8, progress, 4, 2, false);
        var returned = AfterSaleEligibility.availability(8, progress, 4, 1, false);
        assertThat(refund).isEqualTo(new AfterSaleAvailabilityBO(2, 3, true, false));
        assertThat(returned).isEqualTo(new AfterSaleAvailabilityBO(3, 2, true, false));
        for (var row : List.of(refund, returned)) {
            assertThat(row.getRefundOnlyQuantity()).isZero();
            assertThat(row.getReturnRefundQuantity()).isZero();
        }
    }

    @Test
    void onlyReceivedOrdersUseTheExclusiveAfterSaleDeadline() {
        var now = LocalDateTime.of(2026, 12, 17, 12, 0);
        var shop = new Order();
        shop.setStatus(OrderStatus.RECEIVED);
        for (var deadline : new LocalDateTime[]{null, now.minusNanos(1), now}) {
            shop.setExpiredAt(deadline);
            assertThatThrownBy(() -> AfterSaleEligibility.checkDeadline(shop, now))
                    .isInstanceOfSatisfying(BizException.class,
                            error -> assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        }
        shop.setExpiredAt(now.plusNanos(1));
        AfterSaleEligibility.checkDeadline(shop, now);
        shop.setStatus(OrderStatus.SHIPPED);
        shop.setExpiredAt(now.minusDays(1));
        AfterSaleEligibility.checkDeadline(shop, now);
    }

    private void invalid(AfterSaleType type, List<AfterSaleSelectionBO> selections, OrderErrorCode expected) {
        assertThatThrownBy(() -> AfterSaleEligibility.validate(available, type, selections))
                .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.errorCode()).isEqualTo(expected));
    }
}
