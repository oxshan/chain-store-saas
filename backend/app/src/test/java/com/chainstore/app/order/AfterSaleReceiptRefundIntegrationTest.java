package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.AfterSaleRejectService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.api.dto.RefundQuotaDTO;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.AfterSaleRefundService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(60)
class AfterSaleReceiptRefundIntegrationTest extends IntegrationTest {
    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired AfterSaleReceiptService receipts;
    @Autowired AfterSaleRejectService rejections;
    @Autowired OrderAfterSaleService reviews;
    @Autowired PlatformTransactionManager manager;

    @Autowired AfterSaleRefundService registration;
    @Autowired RefundQuotaApi quotas;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired Clock clock;

    private PayPayment paid;
    private Map<String, Object> history;
    private long merchant;
    private long location;
    private long customer;
    private long pay;
    private long shop;
    private long item;
    private long sale;
    private StaffAccess staff;
    private TransactionTemplate transaction;

    @BeforeEach
    void setup() throws Exception {
        merchant = ids.nextId();
        location = ids.nextId();
        customer = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        sale = ids.nextId();
        staff = new StaffAccess(ids.nextId(), ids.nextId(), "STORE_MANAGER", false,
                Set.of(location), Set.of("after-sale:manage"));
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(10);
        paid = MerchantContext.callAs(merchant, this::payment);
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, quantity, goods_amount, promotion_amount, points_used,
                    points_amount, freight_amount, pay_amount, status, visible, reverse_status,
                    refunded_quantity, refunded_amount, created_at, updated_at)
                VALUES (?, ?, ?, 'PAY', NULL, NULL, ?, 1, NULL, 1, 105, 0, 5, 5, 20, 120,
                        'SHIPPED', 1, NULL, NULL, NULL, NOW(3), NOW(3)),
                       (?, ?, ?, 'SHOP', ?, ?, ?, 1, ?, 1, 105, 0, 5, 5, 20, 120,
                        'SHIPPED', 1, 'IN_PROGRESS', NULL, NULL, NOW(3), NOW(3)),
                       (?, ?, ?, 'ITEM', ?, ?, ?, 1, ?, 1, 105, 0, 5, 5, NULL, 100,
                        'SHIPPED', NULL, 'IN_PROGRESS', 0, 0, NOW(3), NOW(3))
                """).params(pay, merchant, numbers.next(), customer,
                shop, merchant, numbers.next(), pay, pay, customer, location,
                item, merchant, numbers.next(), shop, pay, customer, location).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale (id, merchant_id, after_sale_no, shop_order_id, location_id, type,
                    status, reason, refund_amount, refund_points, reviewed_by, reviewed_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', 'PENDING_RETURN', '退货', 120, 5, 71, NOW(3), NOW(3), NOW(3))
                """).params(sale, merchant, numbers.next(), shop, location).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale_item (id, merchant_id, after_sale_id, item_order_id,
                    quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 100, 5, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, sale, item).update();
        mvc.perform(post("/api/mall/v1/{shopCode}/after-sales/{id}/return-shipment", shopCode(merchant), sale)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(customer)))
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                        .content("{\"companyCode\":\"SF\",\"waybillNo\":\"SF" + sale + "\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PENDING_RECEIVE"));
        history = returnHistory();
        assertThat(history).containsEntry("reviewed_by", 71L).containsEntry("return_company_code", "SF")
                .containsEntry("return_waybill_no", "SF" + sale);
        assertThat(history.get("reviewed_at")).isNotNull();
        assertPending(0);
    }

    @AfterEach
    void cleanUp() {
        for (String table : List.of("sys_mq_outbox", "pay_refund", "pay_payment", "ful_shipment_item",
                "ful_shipment", "ord_order_operate_log", "ord_after_sale_item", "ord_after_sale", "ord_order")) {
            jdbc.sql("DELETE FROM " + table + " WHERE merchant_id = ?").param(merchant).update();
        }
        jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(merchant).update();
    }

    @Test
    void receiptReservesItemCashAndFreightOnceAcrossTransactions() {
        String number = confirm();
        assertRegistered(number);
        assertThat(confirm()).isNull();
        assertRegistered(number);
    }

    @Test
    void otherMerchantAndOtherLocationCannotConfirmOrReservePayment() {
        long other = ids.nextId();
        var elsewhere = new StaffAccess(1, 2, "STORE_MANAGER", false, Set.of(ids.nextId()), staff.permissions());
        assertThatThrownBy(() -> as(other, staff, this::confirmInTransaction))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        assertThatThrownBy(() -> as(merchant, elsewhere, this::confirmInTransaction))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        assertPending(0);
        String number = confirm();
        assertRegistered(number);
        MerchantContext.runAs(other, () -> {
            assertThat(refunds.selectByRefundNo(number)).isNull();
            assertThat(quotas.findByPayOrderId(pay)).isEmpty();
        });
    }

    @Test
    void shortagePreservesEarlierPaymentReservationAndAllowsRetryAfterRelease() {
        MerchantContext.runAs(merchant, () -> {
            String previous = registration.register(pay, ids.nextId(), 1L);
            var pending = refunds.selectByRefundNo(previous);
            assertThatThrownBy(this::confirm).isInstanceOfSatisfying(BizException.class,
                    error -> assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.REFUND_QUOTA_EXCEEDED));
            assertPending(1);
            assertThat(refunds.selectByRefundNo(previous)).usingRecursiveComparison().isEqualTo(pending);
            assertThat(refunds.updateRefundResultCas(pending.getId(), RefundStatus.FAILED,
                    null, null, LocalDateTime.now(clock))).isOne();
            assertRegistered(confirm());
            assertThat(refunds.selectByRefundNo(previous).getStatus()).isEqualTo(RefundStatus.FAILED);
        });
    }

    @Test
    void outerFailureAfterRegistrationRollsBackBothWritesAndAllowsRetry() {
        assertThatThrownBy(() -> as(merchant, staff, () -> transaction.execute(tx -> {
            String number = confirmAndRegister();
            assertThat(refunds.selectByRefundNo(number).getAmount()).isEqualTo(120);
            assertQuota(120);
            throw new IllegalStateException("登记后回滚");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("登记后回滚");
        assertPending(0);
        assertRegistered(confirm());
    }

    @Test
    void simultaneousConfirmationsCommitOneRefundAndOneReplay() throws Exception {
        var results = race(false);
        assertThat(results).containsOnlyOnce("replay");
        assertThat(results).filteredOn(result -> !result.equals("replay")).singleElement()
                .satisfies(this::assertRegistered);
    }

    @Test
    void onlyAWinningConfirmationMayReservePaymentWhenRacingRejection() throws Exception {
        var results = race(true);
        if (results.contains("rejected")) {
            assertThat(results).containsExactly("conflict", "rejected");
            assertRejected();
        } else {
            assertThat(results.getLast()).isEqualTo("conflict");
            assertRegistered(results.getFirst());
        }
    }

    @Test
    void rejectedReceiptCannotTriggerRefundOnLateConfirmation() {
        as(merchant, staff, this::reject);
        assertThatThrownBy(this::confirm).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        assertRejected();
    }

    private void assertRejected() {
        assertState("REJECTED", "RETURN_SHIPMENT", "REJECT_RECEIPT");
        assertThat(refundCount()).isZero();
        MerchantContext.runAs(merchant, () -> assertQuota(0));
    }

    private List<String> race(boolean reject) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> compete(barrier, this::confirmInTransaction));
            var second = pool.submit(() -> compete(barrier, reject ? this::reject : this::confirmInTransaction));
            return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private String compete(CyclicBarrier barrier, Supplier<String> action) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        try {
            String result = as(merchant, staff, action);
            return result == null ? "replay" : result;
        } catch (BizException failure) {
            assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT);
            return "conflict";
        }
    }

    private String reject() {
        rejections.rejectReceipt(sale, "退货破损");
        return "rejected";
    }

    private String confirm() {
        return as(merchant, staff, this::confirmInTransaction);
    }

    private String confirmInTransaction() {
        return transaction.execute(tx -> confirmAndRegister());
    }

    private String confirmAndRegister() {
        var intent = receipts.confirmReceipt(sale);
        if (!intent.requiresChannelRefund()) {
            return null;
        }
        return registration.register(intent.getPayOrderId(), intent.getAfterSaleId(), intent.getRefundAmount());
    }

    private <T> T as(long tenant, StaffAccess access, Supplier<T> action) {
        StaffContext.set(access);
        try {
            return MerchantContext.callAs(tenant, action);
        } finally {
            StaffContext.clear();
        }
    }

    private void assertRegistered(String number) {
        assertThat(number).isNotBlank();
        assertState("REFUNDING", "RETURN_SHIPMENT", "CONFIRM_RECEIPT");
        assertThat(jdbc.sql("""
                SELECT operator_id FROM ord_order_operate_log
                WHERE order_id = ? AND operate_type = 'CONFIRM_RECEIPT' AND operator_type = 'STAFF'
                """).param(shop).query(Long.class).single()).isEqualTo(staff.staffId());
        assertReservation();
        MerchantContext.runAs(merchant, () -> {
            assertQuota(120);
            var refund = refunds.selectByRefundNo(number);
            assertThat(refund.getPaymentId()).isEqualTo(paid.getId());
            assertThat(refund.getPayOrderId()).isEqualTo(pay);
            assertThat(refund.getAfterSaleId()).isEqualTo(sale);
            assertThat(refund.getAmount()).isEqualTo(120);
            assertThat(refund.getRefundType()).isEqualTo(RefundType.AFTER_SALE);
            assertThat(refund.getStatus()).isEqualTo(RefundStatus.PROCESSING);
            assertThat(refund.getChannelRefundNo()).isNull();
        });
        assertThat(refundCount()).isOne();
    }

    private void assertPending(long occupied) {
        assertState("PENDING_RECEIVE", "RETURN_SHIPMENT");
        assertReservation();
        assertThat(refundCount()).isZero();
        MerchantContext.runAs(merchant, () -> assertQuota(occupied));
    }

    private long refundCount() {
        return jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE after_sale_id = ?")
                .param(sale).query(Long.class).single();
    }

    private void assertQuota(long occupied) {
        assertThat(quotas.findByPayOrderId(pay)).contains(
                new RefundQuotaDTO(pay, paid.getId(), 120L, 0L, occupied, 120L - occupied));
    }

    private void assertReservation() {
        var review = MerchantContext.callAs(merchant, () -> transaction.execute(tx ->
                reviews.lockAndReview(shop, location, customer)));
        assertThat(review.getPendingFreightAmount()).isEqualTo(20);
        assertThat(review.getShop().getPendingAmount()).isEqualTo(120);
        assertThat(review.getShop().getPendingPoints()).isEqualTo(5);
        assertThat(review.getShop().getPendingQuantity()).isOne();
        assertThat(review.getItems().get(item).getPendingAmount()).isEqualTo(100);
        assertThat(review.getItems().get(item).getPendingQuantity()).isOne();
        assertThat(jdbc.sql("SELECT reverse_status FROM ord_order WHERE id IN (?, ?)")
                .params(shop, item).query(String.class).list()).containsExactly("IN_PROGRESS", "IN_PROGRESS");
    }

    private void assertState(String status, String... actions) {
        assertThat(returnHistory()).isEqualTo(history);
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                .param(sale).query(String.class).single()).isEqualTo(status);
        assertThat(jdbc.sql("SELECT operate_type FROM ord_order_operate_log WHERE order_id = ? ORDER BY id")
                .param(shop).query(String.class).list()).containsExactly(actions);
    }

    private Map<String, Object> returnHistory() {
        return jdbc.sql("""
                SELECT a.reviewed_by, a.reviewed_at, a.return_company_code, a.return_waybill_no,
                       s.id, s.shipped_by, s.waybill_no, i.item_order_id, i.quantity
                FROM ord_after_sale a JOIN ful_shipment s ON s.after_sale_id = a.id
                JOIN ful_shipment_item i ON i.shipment_id = s.id
                WHERE a.id = ? AND s.shipment_type = 'RETURN'
                """).param(sale).query().singleRow();
    }

    private PayPayment payment() {
        var paid = new PayPayment();
        paid.setPayNo("%020d".formatted(ids.nextId()));
        paid.setPayOrderId(pay);
        paid.setChannel(PaymentChannelType.WECHAT_MOCK);
        paid.setScene(PayScene.H5);
        paid.setSubMchid("receipt-refund");
        paid.setAmount(120L);
        paid.setPaidAmount(120L);
        paid.setStatus(PaymentStatus.SUCCESS);
        payments.insert(paid);
        return paid;
    }
}
