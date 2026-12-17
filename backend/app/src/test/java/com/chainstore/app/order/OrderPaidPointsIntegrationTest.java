package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.OrderPaidPointsService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(40)
class OrderPaidPointsIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;
    private static final LocalDateTime PAID_AT = LocalDateTime.parse("2026-12-16T12:58:01.456");

    @Autowired OrderPaidPointsService service;
    @Autowired OrderPayApi payment;
    @Autowired MemberApi members;
    @Autowired PointsApi points;
    @Autowired AfterSaleApplyService applications;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired AfterSaleMapper sales;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired JsonMapper json;

    private long merchant;
    private long member;
    private long pay;
    private long shop;
    private long item;
    private String number;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        ensureMerchant(merchant);
        member = MerchantContext.callAs(merchant, () -> members.ensureMember(CUSTOMER));
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        number = numbers.next();
    }

    @AfterEach
    void clearMessage() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid' AND msg_key = ?")
                .params(merchant, "order-paid:" + number).update();
    }

    @Test
    void originalPayKeySurvivesPartialRefundRuleChangeAndReversal() {
        var event = paid(12345);
        runAs(merchant, () -> {
            assertThat(points.findOriginalEarnedPoints(member, number)).isEmpty();
            assertThat(service.handleOrderPaid(event)).isEqualTo(123);
            changeRate();
            assertThat(service.handleOrderPaid(event)).isEqualTo(123);
            long sale = refundOne();
            assertThat(points.findOriginalEarnedPoints(member, number)).hasValue(123);
            points.revokeEarned(member, 1, "AFTER_SALE:" + sale);
            assertThat(service.handleOrderPaid(event)).isEqualTo(123);
            assertThat(points.findOriginalEarnedPoints(member, number)).hasValue(123);
            assertStats(122, 12345, 1);
        });
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 50})
    void zeroIsRecordedOnceEvenWhenNewRateWouldAwardPoints(long amount) {
        var event = paid(amount);
        assertThat(service.handleOrderPaid(event)).isZero();
        changeRate();
        assertThat(service.handleOrderPaid(event)).isZero();
        runAs(merchant, () -> assertThat(points.findOriginalEarnedPoints(member, number)).hasValue(0));
        assertStats(0, amount, 1);
    }

    @Test
    void refundBeforeDeliveryBlocksFirstAwardAndPreservesMissingLedger() {
        var event = paid(12345);
        runAs(merchant, () -> {
            refundOne();
            reject(event, ORDER_STATUS_CONFLICT);
            assertThat(points.findOriginalEarnedPoints(member, number)).isEmpty();
            assertStats(0, 0, 0);
        });
    }

    @Test
    void rejectsWrongMerchantOrderCustomerAndConflictingLedger() {
        var event = paid(12345);
        long other = ids.nextId();
        ensureMerchant(other);
        runAs(other, () -> {
            reject(event, ORDER_NOT_FOUND);
            assertThat(MerchantContext.require()).isEqualTo(other);
        });
        reject(new OrderPaidEvent(other, pay, number, PAID_AT), ORDER_NOT_FOUND);
        reject(new OrderPaidEvent(merchant, shop, number, PAID_AT), ORDER_NOT_FOUND);
        reject(new OrderPaidEvent(merchant, pay, numbers.next(), PAID_AT), ORDER_NOT_FOUND);
        reject(new OrderPaidEvent(merchant, pay, number, PAID_AT.plusSeconds(1)), ORDER_STATUS_CONFLICT);
        runAs(merchant, () -> {
            long wrong = members.ensureMember(CUSTOMER + 1);
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id = ?").params(wrong, pay).update();
            reject(event, ORDER_STATUS_CONFLICT);
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id = ?").params(member, pay).update();
            points.earn(wrong, 100, number);
            reject(event, MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        });
        assertStats(0, 0, 0);
    }

    @Test
    void outerRollbackAllowsRetry() {
        var event = paid(12345);
        transactions.executeWithoutResult(tx -> {
            assertThat(service.handleOrderPaid(event)).isEqualTo(123);
            assertStats(123, 12345, 1);
            tx.setRollbackOnly();
        });
        assertStats(0, 0, 0);
        assertThat(service.handleOrderPaid(event)).isEqualTo(123);
        assertStats(123, 12345, 1);
    }

    @Test
    void concurrentDeliveriesCommitOneLedgerAndOneOrder() throws Exception {
        var event = paid(12345);
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> deliver = () -> {
            start.await(5, SECONDS);
            return service.handleOrderPaid(event);
        };
        try {
            var first = pool.submit(deliver);
            var second = pool.submit(deliver);
            assertThat(first.get(12, SECONDS)).isEqualTo(123);
            assertThat(second.get(12, SECONDS)).isEqualTo(123);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        assertStats(123, 12345, 1);
    }

    private long refundOne() {
        var caller = new TransactionTemplate(transactions.getTransactionManager());
        caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return caller.execute(tx -> {
            var result = applications.apply(shop, CUSTOMER, AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1)), "退款", null);
            assertThat(result.getPayOrderId()).isEqualTo(pay);
            long id = result.getAfterSaleId();
            assertThat(sales.markRefunded(id, shop, LOCATION, PAID_AT.plusHours(1), null)).isOne();
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            return id;
        });
    }

    private void reject(OrderPaidEvent event, ErrorCode code) {
        assertThatThrownBy(() -> service.handleOrderPaid(event)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(code));
    }

    private void changeRate() {
        assertThat(jdbc.sql("UPDATE plat_merchant_setting SET points_earn_per_yuan = 5 WHERE merchant_id = ?")
                .param(merchant).update()).isOne();
    }

    private void assertStats(int balance, long total, int count) {
        var row = jdbc.sql("SELECT points_balance, total_paid_amount, order_count FROM mbr_member WHERE id = ?")
                .param(member).query().singleRow();
        assertThat(row).containsEntry("points_balance", balance).containsEntry("total_paid_amount", total)
                .containsEntry("order_count", count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'EARN'")
                .param(member).query(Integer.class).single()).isEqualTo(count);
    }

    private OrderPaidEvent paid(long amount) {
        order(pay, "PAY", null, null, amount);
        order(shop, "SHOP", pay, pay, amount);
        order(item, "ITEM", shop, pay, amount);
        runAs(merchant, () -> transactions.executeWithoutResult(tx ->
                payment.markPaid(pay, PAID_AT, amount == 0 ? null : numbers.next())));
        String payload = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND msg_key = ?")
                .params(merchant, "order-paid:" + number).query(String.class).single();
        return json.readValue(payload, OrderPaidEvent.class);
    }

    private void order(long id, String level, Long parent, Long payId, long amount) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'EXPRESS', 2, ?, 100, 0, 0, 0, ?,
                        'CREATED', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, id == pay ? number : numbers.next(), level, parent, payId,
                CUSTOMER, member, LOCATION, amount + 100, amount).update();
    }
}
