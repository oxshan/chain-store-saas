package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FulfillmentReservationsTest {
    private final List<AfterSale> sales = new ArrayList<>();
    private final List<AfterSaleItem> lines = new ArrayList<>();
    private final Order item = new Order();

    @Test
    void reservesOnlyUnshippedUnitsEvenWhenEveryRefundIsZero() {
        sale(RETURN_REFUND, REFUNDED);
        sale(REFUND_ONLY, REFUNDED);
        sale(REFUND_ONLY, REFUNDING);
        sale(REFUND_ONLY, AfterSaleStatus.CANCELLED);
        sale(RETURN_REFUND, AfterSaleStatus.REJECTED);
        var quantities = reservations(2, 1, 2);
        assertThat(quantities.getReserved()).containsExactlyEntriesOf(Map.of(10L, 2));
        assertThat(quantities.required(10L, 4)).isEqualTo(3);
    }

    @Test
    void pendingReturnUsesOnlyShippedUnits() {
        sale(RETURN_REFUND, AfterSaleStatus.PENDING_RECEIVE);
        assertThat(reservations(0, 1, 1).getReserved()).isEmpty();
        conflict(0, 1, 0);
    }

    @Test
    void refusesOverlappingAndInvalidHistories() {
        sale(REFUND_ONLY, REFUNDED);
        conflict(1, 0, 4);
        conflict(1, 0, -1);
        sale(REFUND_ONLY, AfterSaleStatus.PENDING_REVIEW);
        conflict(1, 1, 0);
    }

    private void conflict(int refunded, int pending, int shipped) {
        assertThatThrownBy(() -> reservations(refunded, pending, shipped))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }

    private FulfillmentQuantitiesBO reservations(int refunded, int pending, int shipped) {
        var progress = new AfterSaleProgressBO(refunded, 0, 0, pending, 0, 0);
        var review = new AfterSaleReviewBO(progress, Map.of(10L, progress), 0, 0);
        item.setId(10L);
        item.setQuantity(4);
        item.setRefundedQuantity(refunded);
        item.setRefundedAmount(0L);
        item.setReverseStatus(progress.reverseStatus(4));
        Order shop = new Order();
        shop.setQuantity(4);
        shop.setReverseStatus(item.getReverseStatus());
        return FulfillmentReservations.calculate(shop, List.of(item), sales, lines, review, Map.of(10L, shipped));
    }

    private void sale(AfterSaleType type, AfterSaleStatus status) {
        AfterSale sale = new AfterSale();
        sale.setId(1L + sales.size());
        sale.setType(type);
        sale.setStatus(status);
        sales.add(sale);
        AfterSaleItem line = new AfterSaleItem();
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(10L);
        line.setQuantity(1);
        lines.add(line);
    }
}
