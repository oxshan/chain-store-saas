package com.chainstore.app.order;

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
import com.chainstore.order.bo.AfterSaleReceiptBO;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.AfterSaleRejectService;
import com.chainstore.order.service.OrderAfterSaleService;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(60)
class AfterSaleReceiptIntegrationTest extends IntegrationTest {
    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired AfterSaleReceiptService receipts;
    @Autowired AfterSaleRejectService rejections;
    @Autowired OrderAfterSaleService reviews;
    @Autowired PlatformTransactionManager manager;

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
                    status, reason, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', 'PENDING_RETURN', '退货', 120, 5, NOW(3), NOW(3))
                """).params(sale, merchant, numbers.next(), shop, location).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale_item (id, merchant_id, after_sale_id, item_order_id,
                    quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 100, 5, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, sale, item).update();
        jdbc.sql("UPDATE ord_after_sale SET reviewed_by = 71, reviewed_at = NOW(3) WHERE id = ?")
                .param(sale).update();
        mvc.perform(post("/api/mall/v1/{shopCode}/after-sales/{id}/return-shipment", shopCode(merchant), sale)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(customer)))
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                        .content("{\"companyCode\":\"SF\",\"waybillNo\":\"SF" + sale + "\"}"))
                .andExpect(jsonPath("$.code").value(0));
    }

    @AfterEach
    void cleanOutbox() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchant).update();
    }

    @Test
    void preservesHistoryReservationAndReturnsCashIncludingFreightOnlyOnce() {
        jdbc.sql("UPDATE ord_after_sale SET return_company_code = 'sf' WHERE id = ?").param(sale).update();
        var before = history();
        var result = confirm();
        assertThat(result).isEqualTo(new AfterSaleReceiptBO(pay, sale, 120L, true));
        assertThat(result.requiresChannelRefund()).isTrue();
        var replay = confirm();
        assertThat(replay).isEqualTo(new AfterSaleReceiptBO(pay, sale, 120L, false));
        assertThat(replay.requiresChannelRefund()).isFalse();
        assertThat(history()).isEqualTo(before);
        assertThat(jdbc.sql("SELECT updated_by FROM ord_after_sale WHERE id = ?")
                .param(sale).query(Long.class).single()).isEqualTo(staff.staffId());
        assertThat(status()).isEqualTo("REFUNDING");
        var log = jdbc.sql("""
                SELECT operator_type, operator_id, from_content->>'$.status' AS previous_state,
                       to_content->>'$.status' AS next_state, to_content->>'$.afterSaleId' AS sale_id
                FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'CONFIRM_RECEIPT'
                """).param(shop).query().singleRow();
        assertThat(log).containsEntry("operator_type", "STAFF").containsEntry("operator_id", staff.staffId())
                .containsEntry("previous_state", "PENDING_RECEIVE").containsEntry("next_state", "REFUNDING")
                .containsEntry("sale_id", Long.toString(sale));
        var review = MerchantContext.callAs(merchant, () -> transaction.execute(tx ->
                reviews.lockAndReview(shop, location, customer)));
        assertThat(review.getPendingFreightAmount()).isEqualTo(20);
        assertThat(review.getShop().getPendingAmount()).isEqualTo(120);
        assertThat(review.getShop().getPendingPoints()).isEqualTo(5);
        assertThat(review.getShop().getPendingQuantity()).isOne();
    }

    @Test
    void zeroCashStillProducesLocalIntent() {
        jdbc.sql("""
                UPDATE ord_order SET pay_amount = 0, goods_amount = 5,
                    freight_amount = IF(level = 'ITEM', NULL, 0) WHERE merchant_id = ?
                """).param(merchant).update();
        jdbc.sql("UPDATE ord_after_sale SET refund_amount = 0 WHERE id = ?").param(sale).update();
        jdbc.sql("UPDATE ord_after_sale_item SET refund_amount = 0 WHERE after_sale_id = ?").param(sale).update();
        var result = confirm();
        assertThat(result).isEqualTo(new AfterSaleReceiptBO(pay, sale, 0L, true));
        assertThat(result.requiresChannelRefund()).isFalse();
        assertThat(confirm().isInitiateRefund()).isFalse();
    }

    @Test
    void checksPermissionTenantAndLocation() {
        var clerk = new StaffAccess(1, 1, "CLERK", true, Set.of(), Set.of());
        var other = new StaffAccess(2, 2, "STORE_MANAGER", false, Set.of(location + 1), staff.permissions());
        denied(() -> as(merchant, clerk, this::inTransaction), 101002);
        denied(() -> as(merchant, other, this::inTransaction), 163001);
        denied(() -> as(ids.nextId(), staff, this::inTransaction), 163001);
        assertPending();
    }

    @Test
    void requiresCallerWriteTransactionAndRollbackAllowsRetry() {
        assertThatThrownBy(() -> as(merchant, staff, () -> receipts.confirmReceipt(sale)))
                .isInstanceOf(IllegalTransactionStateException.class);
        transaction.setReadOnly(true);
        denied(this::confirm, 163003);
        transaction.setReadOnly(false);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        denied(this::confirm, 163003);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThatThrownBy(() -> as(merchant, staff, () -> transaction.execute(tx -> {
            assertThat(receipts.confirmReceipt(sale).isInitiateRefund()).isTrue();
            throw new IllegalStateException("登记失败");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("登记失败");
        assertPending();
        assertThat(confirm().isInitiateRefund()).isTrue();
    }

    @Test
    void invalidStateTypeOrBrokenTotalsCannotAdvance() {
        jdbc.sql("UPDATE ord_after_sale SET status = 'PENDING_RETURN' WHERE id = ?").param(sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ord_after_sale SET status = 'PENDING_RECEIVE', type = 'REFUND_ONLY' WHERE id = ?")
                .param(sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ord_after_sale SET type = 'RETURN_REFUND', refund_amount = 119 WHERE id = ?")
                .param(sale).update();
        denied(this::confirm, 163003);
        assertPending();
    }

    @Test
    void refusesMismatchedShipmentItemsSenderWaybillAndOwnership() {
        jdbc.sql("UPDATE ord_after_sale SET return_company_code = 'OTHER' WHERE id = ?").param(sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ord_after_sale SET return_company_code = 'SF' WHERE id = ?").param(sale).update();
        jdbc.sql("UPDATE ful_shipment_item SET item_order_id = ? WHERE merchant_id = ?")
                .params(ids.nextId(), merchant).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ful_shipment_item SET item_order_id = ? WHERE merchant_id = ?")
                .params(item, merchant).update();
        jdbc.sql("UPDATE ful_shipment_item SET quantity = 2 WHERE merchant_id = ?").param(merchant).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ful_shipment_item SET quantity = 1 WHERE merchant_id = ?").param(merchant).update();
        jdbc.sql("UPDATE ful_shipment SET shipped_by = 1 WHERE after_sale_id = ?").param(sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ful_shipment SET shipped_by = ?, waybill_no = 'wrong' WHERE after_sale_id = ?")
                .params(customer, sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ful_shipment SET waybill_no = ?, shop_order_id = ? WHERE after_sale_id = ?")
                .params("SF" + sale, ids.nextId(), sale).update();
        denied(this::confirm, 163003);
        jdbc.sql("UPDATE ful_shipment SET shop_order_id = ?, after_sale_id = ? WHERE after_sale_id = ?")
                .params(shop, ids.nextId(), sale).update();
        denied(this::confirm, 163003);
        assertPending();
    }

    @Test
    void concurrentConfirmationsProduceOneIntent() throws Exception {
        assertThat(race(false)).containsExactlyInAnyOrder("first", "replay");
        assertThat(status()).isEqualTo("REFUNDING");
        assertThat(audits()).containsExactly("CONFIRM_RECEIPT");
    }

    @Test
    void confirmationAndRejectionAreMutuallyExclusive() throws Exception {
        var results = race(true);
        if (results.contains("first")) {
            assertThat(results).containsExactlyInAnyOrder("first", "conflict");
            assertThat(status()).isEqualTo("REFUNDING");
            assertThat(audits()).containsExactly("CONFIRM_RECEIPT");
        } else {
            assertThat(results).containsExactlyInAnyOrder("rejected", "conflict");
            assertThat(status()).isEqualTo("REJECTED");
            assertThat(audits()).containsExactly("REJECT_RECEIPT");
        }
    }

    private List<String> race(boolean reject) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> compete(barrier, false));
            var second = pool.submit(() -> compete(barrier, reject));
            return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private String compete(CyclicBarrier barrier, boolean reject) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        try {
            return as(merchant, staff, () -> {
                if (reject) {
                    rejections.rejectReceipt(sale, "破损");
                    return "rejected";
                }
                return inTransaction().isInitiateRefund() ? "first" : "replay";
            });
        } catch (BizException failure) {
            assertThat(failure.code()).isEqualTo(163003);
            return "conflict";
        }
    }

    private AfterSaleReceiptBO confirm() {
        return as(merchant, staff, this::inTransaction);
    }

    private AfterSaleReceiptBO inTransaction() {
        return transaction.execute(tx -> receipts.confirmReceipt(sale));
    }

    private <T> T as(long tenant, StaffAccess access, Supplier<T> action) {
        StaffContext.set(access);
        try {
            return MerchantContext.callAs(tenant, action);
        } finally {
            StaffContext.clear();
        }
    }

    private void denied(Runnable action, int code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    private void assertPending() {
        assertThat(status()).isEqualTo("PENDING_RECEIVE");
        assertThat(audits()).isEmpty();
    }

    private String status() {
        return jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?").param(sale).query(String.class).single();
    }

    private List<String> audits() {
        return jdbc.sql("""
                SELECT operate_type FROM ord_order_operate_log WHERE order_id = ?
                  AND operate_type IN ('CONFIRM_RECEIPT', 'REJECT_RECEIPT')
                """).param(shop).query(String.class).list();
    }

    private Map<String, Object> history() {
        return jdbc.sql("""
                SELECT reviewed_by, reviewed_at, return_company_code, return_waybill_no, refunded_at
                FROM ord_after_sale WHERE id = ?
                """).param(sale).query().singleRow();
    }
}
