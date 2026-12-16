package com.chainstore.order.service.impl;

import static com.chainstore.order.enums.AfterSaleStatus.CANCELLED;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_REVIEW;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AfterSaleHistoryTest {

    @Test
    void countsCashOncePerSaleAndReleasesOnlyRejectedOrCancelledLines() {
        var first = line(1, 10, 30, 1);
        var second = line(1, 20, 40, 2);
        var pending = line(4, 10, 10, 1);
        var history = AfterSaleHistory.from(shop(), List.of(
                sale(1, REFUNDED, 70, 3), sale(2, REJECTED, 10, 1),
                sale(3, CANCELLED, 10, 1), sale(4, REFUNDING, 100, 1)),
                List.of(first, second, line(2, 10, 10, 1), line(3, 10, 10, 1), pending));
        assertThat(history.refundedAmount()).isEqualTo(70);
        assertThat(history.pendingAmount()).isEqualTo(100);
        assertThat(history.refundedFreightAmount()).isZero();
        assertThat(history.pendingFreightAmount()).isEqualTo(90);
        assertThat(history.refunded()).containsExactly(first, second);
        assertThat(history.pending()).containsExactly(pending);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, names = {"PENDING_REVIEW", "PENDING_RETURN", "PENDING_RECEIVE", "REFUNDING"})
    void zeroCashStillOccupiesItem(AfterSaleStatus status) {
        var current = sale(1, status, 0, 5);
        var item = line(1, 10, 0, 5);
        var history = AfterSaleHistory.from(shop(), List.of(current), List.of(item));
        assertThat(history.pendingAmount()).isZero();
        assertThat(history.pending()).extracting(AfterSaleItem::getQuantity).containsExactly(1);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(current, sale(2, PENDING_REVIEW, 0, 0)),
                List.of(item, line(2, 10, 0, 0)))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsPartialNegativeAndRepeatedFreightAndIncorrectPoints() {
        var first = line(1, 10, 100, 2);
        for (var invalid : List.of(sale(1, REFUNDED, 189, 2), sale(1, REFUNDED, 99, 2),
                sale(1, REFUNDED, 190, 3))) {
            assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(invalid), List.of(first)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        var refunded = sale(1, REFUNDED, 190, 2);
        assertThat(AfterSaleHistory.from(shop(), List.of(refunded), List.of(first)).refundedFreightAmount())
                .isEqualTo(90);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(refunded, sale(2, REFUNDING, 90, 0)),
                List.of(first, line(2, 20, 0, 0)))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingUnknownAndMismatchedRecords() {
        var sale = sale(1, REFUNDING, 0, 0);
        var line = line(1, 10, 0, 0);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(sale), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(), List.of(line)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(sale), List.of(line, line)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(sale(1, null, 0, 0)), List.of(line)))
                .isInstanceOf(IllegalArgumentException.class);
        sale.setShopOrderId(222L);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop(), List.of(sale), List.of(line)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsMaximumCashAndRejectsOverflow() {
        Order shop = shop();
        shop.setPayAmount(Long.MAX_VALUE);
        var sale = sale(1, REFUNDED, Long.MAX_VALUE, Integer.MAX_VALUE);
        var line = line(1, 10, Long.MAX_VALUE, Integer.MAX_VALUE);
        assertThat(AfterSaleHistory.from(shop, List.of(sale), List.of(line)).refundedAmount()).isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> AfterSaleHistory.from(shop, List.of(sale), List.of(line, line(1, 20, 1, 0))))
                .isInstanceOf(ArithmeticException.class);
    }

    private static Order shop() {
        Order shop = new Order();
        shop.setId(100L);
        shop.setLocationId(200L);
        shop.setLevel(OrderLevel.SHOP);
        shop.setFreightAmount(90L);
        shop.setPayAmount(500L);
        return shop;
    }

    private static AfterSale sale(long id, AfterSaleStatus status, long amount, int points) {
        AfterSale sale = new AfterSale();
        sale.setId(id);
        sale.setShopOrderId(100L);
        sale.setLocationId(200L);
        sale.setStatus(status);
        sale.setRefundAmount(amount);
        sale.setRefundPoints(points);
        return sale;
    }

    private static AfterSaleItem line(long saleId, long itemId, long amount, int points) {
        AfterSaleItem item = new AfterSaleItem();
        item.setAfterSaleId(saleId);
        item.setItemOrderId(itemId);
        item.setQuantity(1);
        item.setRefundAmount(amount);
        item.setRefundPoints(points);
        return item;
    }
}
