package com.chainstore.order.service.impl;

import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AfterSaleReconciliationTest {

    private final Order pay = order(1, OrderLevel.PAY, 4, 220, 10);
    private final Order shop = order(2, OrderLevel.SHOP, 4, 220, 10);
    private final Order item = order(3, OrderLevel.ITEM, 3, 100, 5);
    private final Order other = order(4, OrderLevel.ITEM, 1, 100, 5);
    private final List<AfterSale> sales = new ArrayList<>();
    private final List<AfterSaleItem> lines = new ArrayList<>();

    @Test
    void usesActualCashAndPointsWithoutInventingMissingAllocations() {
        add(REFUNDED, item, 1, 32, 2, 0);
        add(REFUNDING, item, 1, 34, 1, 0);
        var result = review();
        var row = result.getItems().get(item.getId());
        assertThat(row.getRefundedAmount()).isEqualTo(32);
        assertThat(row.getRefundedPoints()).isEqualTo(2);
        assertThat(row.getPendingAmount()).isEqualTo(34);
        assertThat(row.getPendingPoints()).isOne();
        assertThat(result.getShop().reverseStatus(4)).isEqualTo("IN_PROGRESS");
    }

    @ParameterizedTest
    @CsvSource({"3,0,0", "1,69,0", "1,1,4", "2,67,3", "2,68,2"})
    void rejectsOverdrawOrUnbalancedLastShareDespiteRemainingShopBudget(int quantity, long amount, int points) {
        add(REFUNDED, item, 1, 32, 2, 0);
        add(REFUNDING, item, quantity, amount, points, 0);
        invalid();
    }

    @Test
    void freightCannotDependOnAnotherPendingSale() {
        add(REFUNDING, item, 3, 100, 5, 20);
        invalid();
        add(REFUNDING, other, 1, 100, 5, 0);
        invalid();
        sales.getLast().setStatus(REFUNDED);
        assertThat(review().getPendingFreightAmount()).isEqualTo(20);
        sales.getFirst().setStatus(REFUNDED);
        assertThat(review().getRefundedFreightAmount()).isEqualTo(20);
    }

    @Test
    void rejectsWrongOwnershipEvenForReleasedLines() {
        add(AfterSaleStatus.CANCELLED, item, 1, 32, 2, 0);
        lines.getFirst().setItemOrderId(999L);
        invalid();
        lines.getFirst().setItemOrderId(item.getId());
        item.setParentOrderId(999L);
        invalid();
        item.setParentOrderId(shop.getId());
        item.setLocationId(999L);
        invalid();
    }

    @Test
    void missingHistoryCannotClearSuccessOrUnknownReverseState() {
        item.setRefundedQuantity(1);
        invalid();
        item.setRefundedQuantity(0);
        shop.setReverseStatus("PARTIAL_REFUNDED");
        invalid();
        shop.setReverseStatus("UNRECOGNIZED");
        invalid();
    }

    @Test
    void orphanedReservationCannotBeSilentlyReleased() {
        item.setReverseStatus("IN_PROGRESS");
        shop.setReverseStatus("IN_PROGRESS");
        invalid();
        add(AfterSaleStatus.REJECTED, other, 1, 100, 5, 0);
        invalid();
        add(AfterSaleStatus.CANCELLED, item, 1, 32, 2, 0);
        assertThat(review().getShop().reverseStatus(4)).isEqualTo("NONE");
    }

    @Test
    void paymentAndShopMustMatchTheOriginalItems() {
        pay.setPayAmount(219L);
        invalid();
        pay.setPayAmount(220L);
        item.setPointsUsed(4);
        invalid();
        item.setPointsUsed(5);
        item.setQuantity(2);
        invalid();
    }

    private AfterSaleReviewBO review() {
        return AfterSaleReconciliation.review(shop, pay, List.of(item, other), sales, lines);
    }

    private void invalid() {
        assertThatThrownBy(this::review).isInstanceOf(IllegalArgumentException.class);
    }

    private void add(AfterSaleStatus status, Order order, int quantity, long amount, int points, long freight) {
        AfterSale sale = new AfterSale();
        sale.setId(sales.size() + 10L);
        sale.setMerchantId(7L);
        sale.setShopOrderId(shop.getId());
        sale.setLocationId(shop.getLocationId());
        sale.setStatus(status);
        sale.setRefundAmount(amount + freight);
        sale.setRefundPoints(points);
        sales.add(sale);
        AfterSaleItem line = new AfterSaleItem();
        line.setMerchantId(7L);
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(order.getId());
        line.setQuantity(quantity);
        line.setRefundAmount(amount);
        line.setRefundPoints(points);
        lines.add(line);
    }

    private static Order order(long id, OrderLevel level, int quantity, long amount, int points) {
        Order order = new Order();
        order.setId(id);
        order.setMerchantId(7L);
        order.setCustomerId(8L);
        order.setLevel(level);
        order.setLocationId(9L);
        order.setPayOrderId(1L);
        order.setParentOrderId(level == OrderLevel.ITEM ? 2L : 1L);
        order.setQuantity(quantity);
        order.setPayAmount(amount);
        order.setFreightAmount(20L);
        order.setPointsUsed(points);
        order.setReverseStatus("NONE");
        order.setRefundedAmount(0L);
        order.setRefundedQuantity(0);
        return order;
    }
}
