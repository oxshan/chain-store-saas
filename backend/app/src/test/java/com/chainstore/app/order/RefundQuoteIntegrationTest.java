package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundQuoteService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class RefundQuoteIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired RefundQuoteService quotes;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired PickupCodeApi codes;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long shop;
    private long pay;
    private long item;
    private long free;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        free = ids.nextId();
        order(pay, "PAY", null, null, 4, 109, 12, 9);
        order(shop, "SHOP", pay, pay, 4, 109, 12, 9);
        order(item, "ITEM", shop, pay, 3, 100, 8, 0);
        order(free, "ITEM", shop, pay, 1, 0, 4, 0);
    }

    @Test
    void recalculatesFromSuccessesWithoutReservingCashPointsOrFreight() {
        MerchantContext.runAs(merchant, () -> {
            var first = quote(item);
            assertThat(first).isEqualTo(new RefundQuoteBO(List.of(new RefundQuoteLineBO(item, 3, 1, 33L, 2)),
                    0L, 33L, 2));
            assertThat(quote(item)).isEqualTo(first);
            assertThat(quote(free)).isEqualTo(new RefundQuoteBO(List.of(new RefundQuoteLineBO(free, 1, 1, 0L, 4)),
                    0L, 0L, 4));
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertThat(orders.selectShopOrderById(shop, LOCATION).getVersion()).isZero();
            assertThat(orders.selectItemOrderById(item, LOCATION).getVersion()).isZero();
            sale(item, REFUNDED, 33, 2);
            assertThat(quote(item).getItems()).containsExactly(new RefundQuoteLineBO(item, 2, 1, 33L, 3));
            sale(item, REFUNDED, 33, 3);
            assertThat(quote(item).getItems()).containsExactly(new RefundQuoteLineBO(item, 1, 1, 34L, 3));
            var last = quotes.quote(shop, CUSTOMER, REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1), new AfterSaleSelectionBO(free, 1)));
            assertThat(last.getFreightAmount()).isEqualTo(9);
            assertThat(last.getRefundAmount()).isEqualTo(43);
            assertThat(last.getRefundPoints()).isEqualTo(7);
            sale(free, REFUNDING, 0, 4);
            fails(ORDER_STATUS_CONFLICT, () -> quote(free));
            assertThat(quote(item).getRefundAmount()).isEqualTo(34);
            assertThat(quote(item).getFreightAmount()).isZero();
        });
    }

    @Test
    void keepsPendingCashSeparateFromSuccessAndRejectsDuplicateSelections() {
        MerchantContext.runAs(merchant, () -> {
            var one = new AfterSaleSelectionBO(item, 1);
            fails(ORDER_STATUS_CONFLICT, () -> quotes.quote(shop, CUSTOMER, REFUND_ONLY, List.of(one, one)));
            sale(item, REFUNDED, 32, 1);
            assertThat(quote(item).getItems()).containsExactly(new RefundQuoteLineBO(item, 2, 1, 34L, 4));
            sale(item, REFUNDING, 34, 4);
            fails(ORDER_STATUS_CONFLICT, () -> quote(item));
            assertThat(quote(free)).isEqualTo(new RefundQuoteBO(List.of(new RefundQuoteLineBO(free, 1, 1, 0L, 4)),
                    0L, 0L, 4));
        });
    }

    @Test
    void splitsPackagesAndRechecksQuantitiesAndIsolationInCallerTransaction() {
        MerchantContext.runAs(merchant, () -> {
            var two = List.of(new AfterSaleSelectionBO(item, 2));
            assertThat(quotes.quote(shop, CUSTOMER, REFUND_ONLY, two).getRefundAmount()).isEqualTo(66);
            shipment(1);
            shipment(2);
            fails(ORDER_STATUS_CONFLICT, () -> quotes.quote(shop, CUSTOMER, REFUND_ONLY, two));
            assertThat(quote(item).getItems().getFirst().getAvailableQuantity()).isOne();
            var caller = new TransactionTemplate(transactions.getTransactionManager());
            caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            caller.executeWithoutResult(status -> assertThat(quotes.quote(shop, CUSTOMER, RETURN_REFUND, two)
                    .getItems()).containsExactly(new RefundQuoteLineBO(item, 2, 2, 66L, 5)));
            caller.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            fails(ORDER_STATUS_CONFLICT, () -> caller.executeWithoutResult(status -> quote(item)));
        });
    }

    @Test
    void hidesOtherMerchantsCustomersLocationsAndInvisibleOrders() {
        MerchantContext.runAs(ids.nextId(), () -> fails(ORDER_NOT_FOUND, () -> quote(item)));
        MerchantContext.runAs(merchant, () -> {
            fails(ORDER_NOT_FOUND, () -> quotes.quote(shop, CUSTOMER + 1, REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1))));
            long foreign = ids.nextId();
            order(foreign, "ITEM", ids.nextId(), ids.nextId(), 1, 0, 4, 0);
            jdbc.sql("UPDATE ord_order SET location_id = ? WHERE id = ?").params(LOCATION + 1, foreign).update();
            fails(ORDER_NOT_FOUND, () -> quote(foreign));
            jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shop).update();
            fails(ORDER_NOT_FOUND, () -> quote(item));
        });
    }

    @Test
    void rejectsInconsistentPayAndNegativeHistoricalRemainders() {
        MerchantContext.runAs(merchant, () -> {
            jdbc.sql("UPDATE ord_order SET pay_amount = 108 WHERE id = ?").param(pay).update();
            fails(ORDER_STATUS_CONFLICT, () -> quote(item));
            jdbc.sql("UPDATE ord_order SET pay_amount = 109 WHERE id = ?").param(pay).update();
            sale(item, REFUNDED, 67, 2);
            fails(ORDER_STATUS_CONFLICT, () -> quote(item));
        });
    }

    @Test
    void refusesBothPathsWhileVerifiedPickupHandlingIsUndecided() {
        MerchantContext.runAs(merchant, () -> {
            jdbc.sql("UPDATE ord_order SET fulfillment_type = 'PICKUP' WHERE id IN (?, ?, ?, ?)")
                    .params(pay, shop, item, free).update();
            var code = codes.createForOrder(shop, LOCATION);
            var used = transactions.execute(status -> codes.verify(code.getCode(), LOCATION, 93));
            jdbc.sql("""
                    UPDATE ord_order SET status = 'RECEIVED', receive_type = 'PICKUP_VERIFY',
                        receive_time = ?, expired_at = ? WHERE id IN (?, ?, ?, ?)
                    """).params(used.getVerifiedAt(), LocalDateTime.now(clock).plusDays(1), pay, shop, item, free)
                    .update();
            fails(ORDER_STATUS_CONFLICT, () -> quote(item));
            fails(ORDER_STATUS_CONFLICT, () -> quotes.quote(shop, CUSTOMER, RETURN_REFUND,
                    List.of(new AfterSaleSelectionBO(item, 1))));
        });
    }

    private RefundQuoteBO quote(long id) {
        return quotes.quote(shop, CUSTOMER, REFUND_ONLY, List.of(new AfterSaleSelectionBO(id, 1)));
    }

    private void fails(OrderErrorCode expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(expected));
    }

    private void order(long id, String level, Long parent, Long payId, int quantity, long cash, int points, long freight) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 90, ?, 'EXPRESS', ?, ?, ?, ?, ?, ?, ?,
                        'PAID', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, payId, CUSTOMER, LOCATION, quantity,
                cash - freight + 2L * points, points, points, points, freight, cash).update();
    }

    private void shipment(int sequence) {
        long id = ids.nextId();
        jdbc.sql("""
                INSERT INTO ful_shipment (id, merchant_id, shop_order_id, shipment_type, package_seq,
                    company_code, waybill_no, shipped_by, shipped_at, created_at, updated_at)
                VALUES (?, ?, ?, 'DELIVERY', ?, 'SF', ?, 1, NOW(3), NOW(3), NOW(3))
                """).params(id, merchant, shop, sequence, "SF" + id).update();
        jdbc.sql("""
                INSERT INTO ful_shipment_item (id, merchant_id, shipment_id, item_order_id, quantity, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, id, item).update();
    }

    private void sale(long itemId, AfterSaleStatus status, long cash, int points) {
        var sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(numbers.next());
        sale.setType(REFUND_ONLY);
        sale.setStatus(status);
        sale.setReason("售后");
        sale.setRefundAmount(cash);
        sale.setRefundPoints(points);
        sale.setCreatedAt(LocalDateTime.now(clock));
        assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
        var line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(itemId);
        line.setQuantity(1);
        line.setRefundAmount(cash);
        line.setRefundPoints(points);
        line.setCreatedAt(sale.getCreatedAt());
        assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
        transactions.executeWithoutResult(transaction -> afterSales.synchronize(shop, LOCATION, CUSTOMER));
    }
}
