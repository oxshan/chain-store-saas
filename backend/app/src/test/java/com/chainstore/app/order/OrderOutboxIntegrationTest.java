package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderOutboxService;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class OrderOutboxIntegrationTest extends IntegrationTest {

    private static final LocalDateTime EXPIRED_AT = LocalDateTime.parse("2026-12-16T13:30:01.123");
    private static final LocalDateTime PAID_AT = LocalDateTime.parse("2026-12-16T13:21:02");

    @Autowired
    OrderOutboxService outbox;
    @Autowired
    OrderMapper orders;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    private final Set<String> orderNumbers = new HashSet<>();

    @AfterEach
    void removeTestMessages() {
        for (String orderNo : orderNumbers) {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE msg_key IN (?, ?)")
                    .params("order-paid:" + orderNo, "order-unpaid-timeout:" + orderNo).update();
        }
    }

    @Test
    void samePayOrderHasOneTimeoutAndOneImmediatePaymentAcrossRetries() {
        runAs(11127301L, () -> {
            Order pay = payOrder(100L);
            transactions.executeWithoutResult(status -> {
                assertThat(orders.insertPayOrder(pay)).isOne();
                assertThat(outbox.registerUnpaidTimeout(pay.getId())).isTrue();
            });
            transactions.executeWithoutResult(status -> {
                assertThat(outbox.registerUnpaidTimeout(pay.getId())).isFalse();
                Order updated = orders.selectPayOrderById(pay.getId());
                updated.setStatus(PAID);
                updated.setPayTime(PAID_AT);
                updated.setUpdatedAt(PAID_AT);
                updated.setExpiredAt(null);
                assertThat(orders.updatePayStatus(updated, CREATED)).isOne();
                assertThat(outbox.registerPaid(pay.getId())).isTrue();
            });
            transactions.executeWithoutResult(status -> assertThat(outbox.registerPaid(pay.getId())).isFalse());

            assertThat(messageCount(pay)).isEqualTo(2);
            assertMessage(pay, "order-unpaid-timeout", EXPIRED_AT, "expiredAt", "2026-12-16T13:30:01+08:00");
            assertMessage(pay, "order-paid", null, "paidAt", "2026-12-16T13:21:02+08:00");
        });
    }

    @Test
    void zeroAmountOrderRegistersOnlyPaymentInCreationTransaction() {
        runAs(11127302L, () -> {
            Order pay = payOrder(0L);
            transactions.executeWithoutResult(status -> {
                assertThat(orders.insertPayOrder(pay)).isOne();
                assertThat(outbox.registerPaid(pay.getId())).isTrue();
            });
            assertThat(messageCount(pay)).isOne();
            assertMessage(pay, "order-paid", null, "paidAt", "2026-12-16T13:21:02+08:00");
        });
    }

    @Test
    void rollbackRemovesBothTheOrderAndItsMessage() {
        runAs(11127303L, () -> {
            for (long amount : List.of(0L, 100L)) {
                Order pay = payOrder(amount);
                transactions.executeWithoutResult(status -> {
                    assertThat(orders.insertPayOrder(pay)).isOne();
                    boolean registered = amount == 0 ? outbox.registerPaid(pay.getId())
                            : outbox.registerUnpaidTimeout(pay.getId());
                    assertThat(registered).isTrue();
                    assertThat(messageCount(pay)).isOne();
                    status.setRollbackOnly();
                });
                assertThat(orders.selectPayOrderById(pay.getId())).isNull();
                assertThat(messageCount(pay)).isZero();
            }
        });
    }

    @Test
    void cannotRegisterForAnotherMerchantOrWithoutContextOrTransaction() {
        for (long amount : List.of(0L, 100L)) {
            long owner = 11127304L + amount;
            Order pay = MerchantContext.callAs(owner, () -> payOrder(amount));
            runAs(owner, () -> transactions.executeWithoutResult(status -> assertThat(orders.insertPayOrder(pay)).isOne()));
            Runnable register = amount == 0 ? () -> outbox.registerPaid(pay.getId())
                    : () -> outbox.registerUnpaidTimeout(pay.getId());
            runAs(owner, () -> assertThatThrownBy(register::run).isInstanceOf(IllegalTransactionStateException.class));
            assertThatThrownBy(() -> transactions.executeWithoutResult(status -> register.run()))
                    .isInstanceOf(MissingMerchantContextException.class);
            runAs(11127305L, () -> assertThatThrownBy(() -> transactions.executeWithoutResult(status -> register.run()))
                    .isInstanceOfSatisfying(BizException.class,
                            failure -> assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND)));
            assertThat(messageCount(pay)).isZero();
        }
    }

    @Test
    @Timeout(30)
    void concurrentRegistrationsHaveOneWinner() throws Exception {
        long merchantId = 11127306L;
        Order pay = MerchantContext.callAs(merchantId, () -> payOrder(0L));
        runAs(merchantId, () -> transactions.executeWithoutResult(status -> assertThat(orders.insertPayOrder(pay)).isOne()));
        var barrier = new CyclicBarrier(2);
        Callable<Boolean> register = () -> {
            barrier.await(5, SECONDS);
            return MerchantContext.callAs(merchantId, () -> transactions.execute(status -> outbox.registerPaid(pay.getId())));
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(register);
            var second = pool.submit(register);
            assertThat(List.of(first.get(10, SECONDS), second.get(10, SECONDS))).containsExactlyInAnyOrder(true, false);
            assertThat(messageCount(pay)).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    private Order payOrder(long amount) {
        long merchantId = MerchantContext.require();
        Order pay = new Order();
        pay.setId(9007199254740993L + merchantId);
        pay.setOrderNo("20261216%010d".formatted(merchantId));
        orderNumbers.add(pay.getOrderNo());
        pay.setLevel(OrderLevel.PAY);
        pay.setCustomerId(101L);
        pay.setMemberId(102L);
        pay.setQuantity(1);
        pay.setGoodsAmount(100L);
        pay.setPromotionAmount(100L - amount);
        pay.setPointsAmount(0L);
        pay.setPointsUsed(0);
        pay.setFreightAmount(0L);
        pay.setPayAmount(amount);
        pay.setStatus(amount == 0 ? PAID : CREATED);
        pay.setExpiredAt(amount == 0 ? null : EXPIRED_AT);
        pay.setPayTime(amount == 0 ? PAID_AT : null);
        pay.setCreatedAt(PAID_AT.minusMinutes(1));
        return pay;
    }

    private long messageCount(Order pay) {
        return jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE msg_key IN (?, ?)")
                .params("order-paid:" + pay.getOrderNo(), "order-unpaid-timeout:" + pay.getOrderNo())
                .query(Long.class).single();
    }

    private void assertMessage(Order pay, String topic, LocalDateTime deliverAt, String timeField, String timeValue) {
        Map<String, Object> row = jdbc.sql("""
                SELECT merchant_id, topic, status, deliver_at, payload FROM sys_mq_outbox WHERE msg_key = ?
                """).param(topic + ":" + pay.getOrderNo()).query().singleRow();
        assertThat(row.get("merchant_id")).isEqualTo(MerchantContext.require());
        assertThat(row.get("topic")).isEqualTo(topic);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("deliver_at")).isEqualTo(deliverAt);
        assertThat(json.readTree((String) row.get("payload"))).isEqualTo(json.valueToTree(Map.of(
                "merchantId", Long.toString(MerchantContext.require()), "payOrderId", pay.getId().toString(),
                "payOrderNo", pay.getOrderNo(), timeField, timeValue)));
    }
}
