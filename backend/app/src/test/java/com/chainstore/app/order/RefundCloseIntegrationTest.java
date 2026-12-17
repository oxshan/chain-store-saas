package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.RefundCloseMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.OrderAutoCompleteService;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.RefundCloseService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class RefundCloseIntegrationTest extends IntegrationTest {

    @Autowired RefundCloseService refunds;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired OrderAutoConfirmService confirm;
    @Autowired OrderAutoCompleteService complete;
    @Autowired OrderMapper orders;
    @Autowired RefundCloseMapper closing;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long pay;
    private long shop;
    private long item;
    private LocalDateTime received;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        received = LocalDateTime.now(clock).minusDays(2).withNano(0);
    }

    @Test
    void closesAfterLastSuccessAndPreservesHistoryOnReplayAndTimers() {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            long first = request(item, 1, 50, 4, 0);
            succeed(first);
            assertThat(orders.selectShopOrderByIdOnly(shop).getReverseStatus()).isEqualTo("PARTIAL_REFUNDED");
            long last = request(item, 1, 50, 4, 12);
            replay(first);
            reject(ORDER_STATUS_CONFLICT, () -> replay(last));
            assertThat(orders.selectShopOrderByIdOnly(shop).getReverseStatus()).isEqualTo("IN_PROGRESS");
            assertThat(complete.autoCompleteIfExpired(shop)).isFalse();
            assertLogs(0);
            succeed(last);
            var closed = orders.selectItemOrderById(item, 82);
            assertThat(closed.getRefundedQuantity()).isEqualTo(2);
            assertThat(closed.getRefundedAmount()).isEqualTo(100);
            replay(first);
            replay(last);
            assertThat(confirm.autoConfirmIfExpired(shop)).isFalse();
            assertThat(complete.autoCompleteIfExpired(shop)).isFalse();
            assertThat(orders.selectItemOrderById(item, 82).getVersion()).isEqualTo(closed.getVersion());
            assertClosed();
        });
    }

    @Test
    void protectsShippedOrderFromAutomaticReceiptAfterClose() {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            jdbc.sql("""
                    UPDATE ord_order SET status = 'SHIPPED', receive_time = NULL, receive_type = NULL
                    WHERE id IN (?, ?, ?)
                    """).params(pay, shop, item).update();
            succeed(request(item, 2, 100, 8, 12));
            assertThat(confirm.autoConfirmIfExpired(shop)).isFalse();
            var parent = orders.selectShopOrderByIdOnly(shop);
            assertThat(parent.getStatus()).isEqualTo(CLOSED);
            assertThat(parent.getShipTime()).isEqualTo(received.minusDays(1));
            assertThat(parent.getReceiveTime()).isNull();
            assertThat(parent.getExpiredAt()).isNull();
            assertLogs(3);
        });
    }

    @Test
    void freeUnitsStillRequireFullQuantity() {
        MerchantContext.runAs(merchant, () -> {
            create(0, 0, 0);
            succeed(request(item, 1, 0, 0, 0));
            assertThat(orders.selectPayOrderById(pay).getStatus()).isEqualTo(RECEIVED);
            assertLogs(0);
            succeed(request(item, 1, 0, 0, 0));
            assertClosed();
        });
    }

    @Test
    void leavesPreviouslyClosedItemUntouchedInMixedOrder() {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            long old = ids.nextId();
            insert(old, "ITEM", shop, 1, 0, 0, null);
            jdbc.sql("UPDATE ord_order SET quantity = 3 WHERE id IN (?, ?)").params(shop, pay).update();
            succeed(request(old, 1, 0, 0, 0));
            jdbc.sql("""
                    UPDATE ord_order SET status = 'CLOSED', status_ex = NULL, expired_at = NULL, version = 42
                    WHERE id = ?
                    """).param(old).update();
            succeed(request(item, 2, 100, 8, 12));
            var previous = orders.selectItemOrderById(old, 82);
            assertThat(previous.getVersion()).isEqualTo(42);
            assertThat(previous.getCancelReason()).isNull();
            assertClosed();
        });
    }

    @Test
    void validatesScopeBeforeAndAfterCloseAndRejectsDamagedReplay() {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            long sale = request(item, 2, 100, 8, 12);
            assertThatThrownBy(() -> refunds.closeIfFullyRefunded(shop, 82, 71, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);
            hidden(sale);
            succeed(sale);
            hidden(sale);
            jdbc.sql("UPDATE ord_order SET refunded_quantity = 1 WHERE id = ?").param(item).update();
            reject(ORDER_STATUS_CONFLICT, () -> replay(sale));
            assertLogs(3);
        });
    }

    @Test
    void rollsBackSuccessProgressAndLogsBeforeRetry() {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            long sale = request(item, 2, 100, 8, 12);
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(tx -> {
                mark(sale);
                replay(sale);
            }));
            transactions.executeWithoutResult(tx -> {
                succeed(sale);
                assertClosed();
                tx.setRollbackOnly();
            });
            assertLogs(0);
            assertThat(orders.selectItemOrderById(item, 82).getRefundedQuantity()).isZero();
            assertThat(sales.selectByShop(shop, 82, 71).getFirst().getStatus()).isEqualTo(AfterSaleStatus.REFUNDING);
            succeed(sale);
            assertClosed();
        });
    }

    @ParameterizedTest
    @CsvSource({"2,100,8,0", "2,99,8,12", "2,100,7,12"})
    void rejectsIncompleteSettlement(int quantity, long cash, int points, long freight) {
        MerchantContext.runAs(merchant, () -> {
            create(100, 8, 12);
            long sale = request(item, 2, 100, 8, 12);
            jdbc.sql("UPDATE ord_after_sale SET refund_amount = ?, refund_points = ? WHERE id = ?")
                    .params(cash + freight, points, sale).update();
            jdbc.sql("""
                    UPDATE ord_after_sale_item SET quantity = ?, refund_amount = ?, refund_points = ?
                    WHERE after_sale_id = ?
                    """).params(quantity, cash, points, sale).update();
            reject(ORDER_STATUS_CONFLICT, () -> succeed(sale));
            assertLogs(0);
        });
    }

    @Test
    void serializesConcurrentCloseAndRejectsStaleWrites() throws Exception {
        long sale = MerchantContext.callAs(merchant, () -> {
            create(100, 8, 12);
            long target = request(item, 2, 100, 8, 12);
            transactions.executeWithoutResult(tx -> {
                mark(target);
                afterSales.synchronize(shop, 82, 71);
                var stale = orders.selectShopOrderByIdOnly(shop);
                stale.setVersion(stale.getVersion() - 1);
                assertThat(closing.close(stale, LocalDateTime.now(clock))).isZero();
            });
            return target;
        });
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Void> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            MerchantContext.runAs(merchant, () -> replay(sale));
            return null;
        };
        try {
            var first = pool.submit(callback);
            var second = pool.submit(callback);
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, this::assertClosed);
    }

    private void hidden(long sale) {
        MerchantContext.runAs(ids.nextId(), () -> reject(ORDER_NOT_FOUND, () -> replay(sale)));
        reject(ORDER_NOT_FOUND, () -> replay(ids.nextId()));
        reject(ORDER_NOT_FOUND, () -> transactions.executeWithoutResult(tx ->
                refunds.closeIfFullyRefunded(shop, 83, 71, sale)));
        reject(ORDER_NOT_FOUND, () -> transactions.executeWithoutResult(tx ->
                refunds.closeIfFullyRefunded(shop, 82, 72, sale)));
    }

    private void reject(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private void assertClosed() {
        var payment = orders.selectPayOrderById(pay);
        var parent = orders.selectShopOrderByIdOnly(shop);
        var child = orders.selectItemOrderById(item, 82);
        assertThat(payment.getReverseStatus()).isNull();
        assertThat(parent.getReverseStatus()).isEqualTo("REFUNDED");
        assertThat(child.getReverseStatus()).isEqualTo("REFUNDED");
        assertThat(List.of(payment, parent, child)).allSatisfy(order -> {
            assertThat(order.getStatus()).isEqualTo(CLOSED);
            assertThat(order.getCancelReason()).isEqualTo("REFUNDED");
            assertThat(order.getCancelTime()).isNotNull();
            assertThat(order.getStatusEx()).isNull();
            assertThat(order.getExpiredAt()).isNull();
            assertThat(order.getShipTime()).isEqualTo(received.minusDays(1));
            assertThat(order.getReceiveTime()).isEqualTo(received);
            assertThat(order.getReceiveType()).isEqualTo("PICKUP_VERIFY");
        });
        assertLogs(3);
    }

    private void assertLogs(int count) {
        var logged = jdbc.sql("""
                SELECT order_id FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'CLOSE'
                AND operator_type = 'SYSTEM' AND operator_id IS NULL ORDER BY id
                """).param(merchant).query(Long.class).list();
        assertThat(logged).hasSize(count);
        if (count > 0) {
            assertThat(logged).containsExactly(item, shop, pay);
        }
    }

    private void replay(long sale) {
        transactions.executeWithoutResult(tx -> refunds.closeIfFullyRefunded(shop, 82, 71, sale));
    }

    private void succeed(long sale) {
        transactions.executeWithoutResult(tx -> {
            mark(sale);
            afterSales.synchronize(shop, 82, 71);
            refunds.closeIfFullyRefunded(shop, 82, 71, sale);
        });
    }

    private void mark(long sale) {
        afterSales.lockAndReview(shop, 82, 71);
        assertThat(sales.markRefunded(sale, shop, 82, LocalDateTime.now(clock), null)).isOne();
    }

    private long request(long child, int quantity, long cash, int points, long freight) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, 82, 71);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(82L);
            sale.setType(child == item ? AfterSaleType.RETURN_REFUND : AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("退款");
            sale.setRefundAmount(cash + freight);
            sale.setRefundPoints(points);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, 71)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(child);
            line.setQuantity(quantity);
            line.setRefundAmount(cash);
            line.setRefundPoints(points);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, 82)).isOne();
            afterSales.synchronize(shop, 82, 71);
            return sale.getId();
        });
    }

    private void create(long cash, int points, long freight) {
        insert(pay, "PAY", null, 2, cash, points, freight);
        insert(shop, "SHOP", pay, 2, cash, points, freight);
        insert(item, "ITEM", shop, 2, cash, points, null);
    }

    private void insert(long id, String level, Long parent, int quantity, long cash, int points, Long freight) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                  customer_id, member_id, location_id, quantity, goods_amount, promotion_amount, points_used,
                  points_amount, freight_amount, pay_amount, status, status_ex, reverse_status, refunded_quantity,
                  refunded_amount, expired_at, ship_time, receive_time, receive_type, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 71, 90, ?, ?, ?, 0, ?, ?, ?, ?, 'RECEIVED', 'SIGNED_AUTO_CONFIRM',
                  ?, ?, ?, ?, ?, ?, 'PICKUP_VERIFY', NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, parent == null ? null : pay,
                parent == null ? null : 82, quantity, cash + points, points, points, freight,
                cash + (freight == null ? 0 : freight), parent == null ? null : "NONE",
                freight == null ? 0 : null, freight == null ? 0 : null,
                received.plusDays(1), received.minusDays(1), received).update();
    }
}
