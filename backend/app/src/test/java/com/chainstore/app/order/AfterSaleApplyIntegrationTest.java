package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class AfterSaleApplyIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired AfterSaleApplyService applications;
    @Autowired OrderOperateLogMapper logs;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private TransactionTemplate caller;
    private long merchant;
    private long shop;
    private long pay;
    private long item;
    private long free;

    @BeforeEach
    void prepare() {
        caller = new TransactionTemplate(transactions.getTransactionManager());
        caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        caller.setTimeout(10);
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
    void reservesLastSharesAndFreightOnceWithCustomerLog() {
        MerchantContext.runAs(merchant, () -> {
            refunded(2);
            refunded(3);
            var result = caller.execute(tx -> applications.apply(shop, CUSTOMER, REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1), new AfterSaleSelectionBO(free, 1)),
                    "原因".repeat(32), "说".repeat(500)));
            assertThat(result.getStatus()).isEqualTo(REFUNDING);
            assertThat(result.isInitiateRefund()).isTrue();
            assertThat(result.getPayOrderId()).isEqualTo(pay);
            assertThat(result.getRefundAmount()).isEqualTo(43);
            assertThat(result.getRefundPoints()).isEqualTo(7);
            assertThat(result.getAfterSaleNo()).hasSize(18);
            var saved = sales.selectByShop(shop, LOCATION, CUSTOMER).stream()
                    .filter(row -> row.getId().equals(result.getAfterSaleId())).findFirst().orElseThrow();
            assertThat(saved.getAfterSaleNo()).isEqualTo(result.getAfterSaleNo());
            assertThat(saved.getRefundAmount()).isEqualTo(43);
            assertThat(saved.getRefundPoints()).isEqualTo(7);
            assertThat(saved.getReason()).isEqualTo("原因".repeat(32));
            assertThat(saved.getDescription()).isEqualTo("说".repeat(500));
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER))
                    .filteredOn(row -> row.getAfterSaleId().equals(saved.getId()))
                    .extracting(AfterSaleItem::getItemOrderId, AfterSaleItem::getQuantity,
                            AfterSaleItem::getRefundAmount, AfterSaleItem::getRefundPoints)
                    .containsExactlyInAnyOrder(tuple(item, 1, 34L, 3), tuple(free, 1, 0L, 4));
            assertThat(logs.selectShopLogs(shop, LOCATION)).singleElement().satisfies(log -> {
                assertThat(log.getOperateType()).isEqualTo("AFTER_SALE_APPLY");
                assertThat(log.getOperatorType()).isEqualTo("CUSTOMER");
                assertThat(log.getOperatorId()).isEqualTo(CUSTOMER);
                assertThat(log.getToContent()).contains(saved.getId().toString(), "REFUNDING");
            });
            fails(ORDER_STATUS_CONFLICT, () -> apply(item));
        });
    }

    @Test
    void checksSplitPackagesAndKeepsReturnPendingReview() {
        MerchantContext.runAs(merchant, () -> {
            shipment(1);
            shipment(2);
            var two = List.of(new AfterSaleSelectionBO(item, 2));
            fails(ORDER_STATUS_CONFLICT, () -> caller.execute(tx ->
                    applications.apply(shop, CUSTOMER, REFUND_ONLY, two, "退款", null)));
            var result = caller.execute(tx -> applications.apply(shop, CUSTOMER, RETURN_REFUND, two, "退货", null));
            assertThat(result.getStatus()).isEqualTo(AfterSaleStatus.PENDING_REVIEW);
            assertThat(result.isInitiateRefund()).isFalse();
            assertThat(result.getRefundAmount()).isEqualTo(66);
            assertThat(result.getRefundPoints()).isEqualTo(5);
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).singleElement()
                    .extracting(AfterSale::getStatus).isEqualTo(AfterSaleStatus.PENDING_REVIEW);
            fails(ORDER_STATUS_CONFLICT, () -> apply(item));
            assertThat(apply(free).getRefundAmount()).isZero();
        });
    }

    @Test
    void requiresCallerWriteTransactionAndRollsBackBeforeRetry() {
        MerchantContext.runAs(merchant, () -> {
            assertThatThrownBy(() -> submit(CUSTOMER, free)).isInstanceOf(IllegalTransactionStateException.class);
            caller.setReadOnly(true);
            fails(ORDER_STATUS_CONFLICT, () -> apply(free));
            caller.setReadOnly(false);
            caller.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            fails(ORDER_STATUS_CONFLICT, () -> apply(free));
            caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            assertThatThrownBy(() -> caller.executeWithoutResult(tx -> {
                var result = submit(CUSTOMER, free);
                assertThat(result.isInitiateRefund()).isTrue();
                assertThat(result.getRefundAmount()).isZero();
                assertThat(result.getRefundPoints()).isEqualTo(4);
                assertThat(orders.selectItemOrderById(free, LOCATION).getReverseStatus()).isEqualTo("IN_PROGRESS");
                throw new IllegalStateException("外层登记失败");
            })).isInstanceOf(IllegalStateException.class).hasMessage("外层登记失败");
            assertEmpty();
            assertThat(apply(free).getRefundPoints()).isEqualTo(4);
            fails(ORDER_STATUS_CONFLICT, () -> apply(free));
            assertThat(orders.selectShopOrderById(shop, LOCATION).getReverseStatus()).isEqualTo("IN_PROGRESS");
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).hasSize(1);
        });
    }

    @Test
    void rejectsForeignOwnersHiddenOrdersOtherLocationsAndRepeatedItems() {
        MerchantContext.runAs(ids.nextId(), () -> fails(ORDER_NOT_FOUND, () -> apply(item)));
        MerchantContext.runAs(merchant, () -> {
            fails(ORDER_NOT_FOUND, () -> caller.execute(tx -> submit(CUSTOMER + 1, item)));
            var one = new AfterSaleSelectionBO(item, 1);
            fails(ORDER_STATUS_CONFLICT, () -> caller.execute(tx ->
                    applications.apply(shop, CUSTOMER, REFUND_ONLY, List.of(one, one), "退款", null)));
            long other = ids.nextId();
            order(other, "ITEM", ids.nextId(), ids.nextId(), 1, 0, 4, 0);
            jdbc.sql("UPDATE ord_order SET location_id = ? WHERE id = ?").params(LOCATION + 1, other).update();
            fails(ORDER_NOT_FOUND, () -> apply(other));
            jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shop).update();
            fails(ORDER_NOT_FOUND, () -> apply(item));
            assertEmpty();
        });
    }

    @Test
    void concurrentRequestsCannotReserveTheSameItemTwice() throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<String> request = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            try {
                return MerchantContext.callAs(merchant, () -> apply(item).getStatus().name());
            } catch (BizException error) {
                assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT);
                return "CONFLICT";
            }
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(request);
            var second = pool.submit(request);
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("REFUNDING", "CONFLICT");
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).singleElement()
                    .extracting(AfterSale::getRefundAmount).isEqualTo(33L);
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).hasSize(1);
            assertThat(logs.selectShopLogs(shop, LOCATION)).hasSize(1);
            assertThat(orders.selectItemOrderById(item, LOCATION).getReverseStatus()).isEqualTo("IN_PROGRESS");
        });
    }

    private void assertEmpty() {
        assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
        assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
        assertThat(logs.selectShopLogs(shop, LOCATION)).isEmpty();
        assertThat(orders.selectShopOrderById(shop, LOCATION).getReverseStatus()).isEqualTo("NONE");
        assertThat(orders.selectItemOrderById(free, LOCATION).getReverseStatus()).isEqualTo("NONE");
    }

    private AfterSaleApplicationBO apply(long id) {
        return caller.execute(tx -> submit(CUSTOMER, id));
    }

    private AfterSaleApplicationBO submit(long customer, long id) {
        return applications.apply(shop, customer, REFUND_ONLY, List.of(new AfterSaleSelectionBO(id, 1)), "退款", null);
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

    private void refunded(int points) {
        var sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(numbers.next());
        sale.setType(REFUND_ONLY);
        sale.setStatus(REFUNDED);
        sale.setReason("售后");
        sale.setRefundAmount(33L);
        sale.setRefundPoints(points);
        sale.setCreatedAt(LocalDateTime.now(clock));
        assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
        var line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(item);
        line.setQuantity(1);
        line.setRefundAmount(33L);
        line.setRefundPoints(points);
        line.setCreatedAt(sale.getCreatedAt());
        assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
        transactions.executeWithoutResult(transaction -> afterSales.synchronize(shop, LOCATION, CUSTOMER));
    }
}
