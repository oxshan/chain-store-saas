package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.service.OrderAfterSaleService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(60)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AfterSaleRejectIntegrationTest extends IntegrationTest {
    private static final String PATH = "/api/merchant/v1/after-sales/{id}/";
    private final long merchant = ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
    private final long location = merchant + 1;
    private final long customer = merchant + 2;

    @Autowired JdbcClient jdbc;
    @MockitoSpyBean SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired OrderAfterSaleService reviews;
    @Autowired TransactionTemplate transactions;
    @Autowired JsonMapper json;

    private long shop;
    private long item;
    private long sale;
    private String owner;

    @BeforeEach
    void setup() {
        owner = merchantToken(merchant);
        long pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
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
        sale = reserve(item, 120);
    }

    @Test
    void reviewReleasesFreightCashQuantityAndPointsExactlyOnce() throws Exception {
        String key = key();
        String reason = "拒".repeat(255);
        assertThat(review().getPendingFreightAmount()).isEqualTo(20);
        request(owner, "reject", reason, key).andExpect(jsonPath("$.code").value(0));
        request(owner, "reject", reason, key).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.code").value(0));
        request(owner, "reject", "变更", key()).andExpect(jsonPath("$.code").value(163003));
        var row = jdbc.sql("""
                SELECT status, reject_reason, reviewed_by, reviewed_at, updated_at, refunded_at
                FROM ord_after_sale WHERE id = ?
                """).param(sale).query().singleRow();
        assertThat(row).containsEntry("status", "REJECTED").containsEntry("reject_reason", reason)
                .containsEntry("reviewed_by", ensureStaff(merchant, "OWNER"))
                .containsEntry("reviewed_at", row.get("updated_at")).containsEntry("refunded_at", null);
        assertAudit("REJECT", "PENDING_REVIEW", reason);
        assertThat(reverse(shop)).isEqualTo("NONE");
        assertThat(reverse(item)).isEqualTo("NONE");
        var released = review();
        assertThat(released.getPendingFreightAmount()).isZero();
        assertThat(released.getShop().getPendingQuantity()).isZero();
        assertThat(released.getShop().getPendingAmount()).isZero();
        assertThat(released.getShop().getPendingPoints()).isZero();
        assertThat(released.getShop().getRefundedAmount()).isZero();
        reserve(item, 120);
        assertThat(review().getShop().getPendingAmount()).isEqualTo(120);
    }

    @Test
    void receiptRejectionPreservesReviewAndRegisteredShipment() throws Exception {
        jdbc.sql("""
                UPDATE ord_after_sale SET status = 'PENDING_RETURN', reviewed_by = 71, reviewed_at = NOW(3)
                WHERE id = ?
                """).param(sale).update();
        var reviewed = jdbc.sql("SELECT reviewed_at FROM ord_after_sale WHERE id = ?")
                .param(sale).query().singleRow().get("reviewed_at");
        String waybill = "SF" + sale;
        mvc.perform(post("/api/mall/v1/{shopCode}/after-sales/{id}/return-shipment", shopCode(merchant), sale)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(customer)))
                        .header("Idempotency-Key", key()).contentType("application/json")
                        .content("{\"companyCode\":\"SF\",\"waybillNo\":\"" + waybill + "\"}"))
                .andExpect(jsonPath("$.code").value(0));
        try {
            request(owner, "reject", "错误阶段", key()).andExpect(jsonPath("$.code").value(163003));
            String key = key();
            request(owner, "reject-receipt", "  包裹破损  ", key).andExpect(jsonPath("$.code").value(0));
            request(owner, "reject-receipt", "包裹破损", key)
                    .andExpect(header().string("Idempotency-Replayed", "true"));
            var row = jdbc.sql("""
                    SELECT status, reject_reason, reviewed_by, reviewed_at, updated_by, return_company_code, return_waybill_no
                    FROM ord_after_sale WHERE id = ?
                    """).param(sale).query().singleRow();
            assertThat(row).containsEntry("status", "REJECTED").containsEntry("reject_reason", "包裹破损")
                    .containsEntry("reviewed_by", 71L).containsEntry("reviewed_at", reviewed)
                    .containsEntry("updated_by", ensureStaff(merchant, "OWNER"))
                    .containsEntry("return_company_code", "SF").containsEntry("return_waybill_no", waybill);
            assertThat(jdbc.sql("SELECT waybill_no FROM ful_shipment WHERE after_sale_id = ?")
                    .param(sale).query(String.class).single()).isEqualTo(waybill);
            assertThat(reverse(shop)).isEqualTo("NONE");
            assertAudit("REJECT_RECEIPT", "PENDING_RECEIVE", "包裹破损");
        } finally {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchant).update();
        }
    }

    @Test
    void bothActionsEnforcePermissionScopeValidationAndState() throws Exception {
        String manager = merchantToken(merchant, "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, ensureStaff(merchant, "STORE_MANAGER"), location + 1).update();
        for (String action : List.of("reject", "reject-receipt")) {
            request(merchantToken(merchant, "CLERK"), action, "拒绝", key()).andExpect(status().isForbidden());
            request(manager, action, "拒绝", key()).andExpect(jsonPath("$.code").value(163001));
            request(merchantToken(merchant + 100), action, "拒绝", key()).andExpect(jsonPath("$.code").value(163001));
            mvc.perform(post(PATH + action, sale).header("Authorization", owner).contentType("application/json")
                    .content("{}")).andExpect(jsonPath("$.code").value(100003));
            mvc.perform(post(PATH + action, sale).header("Authorization", owner).header("Idempotency-Key", key())
                    .contentType("application/json").content("{}")).andExpect(jsonPath("$.code").value(100001));
            for (String reason : List.of(" ", "拒".repeat(256))) {
                request(owner, action, reason, key()).andExpect(jsonPath("$.code").value(100001));
            }
        }
        request(owner, "reject-receipt", "未寄回", key()).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET type = 'REFUND_ONLY', status = 'REFUNDING' WHERE id = ?")
                .param(sale).update();
        request(owner, "reject", "仅退款", key()).andExpect(jsonPath("$.code").value(163003));
        assertThat(reverse(item)).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ?")
                .param(shop).query(Integer.class).single()).isZero();
    }

    @Test
    void otherPendingItemRemainsReserved() throws Exception {
        long otherItem = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, quantity, goods_amount, promotion_amount, points_used,
                    points_amount, pay_amount, status, reverse_status, refunded_quantity, refunded_amount, created_at, updated_at)
                SELECT ?, merchant_id, ?, level, parent_order_id, pay_order_id, customer_id, member_id, location_id,
                    quantity, goods_amount, promotion_amount, points_used, points_amount, pay_amount, status,
                    reverse_status, refunded_quantity, refunded_amount, NOW(3), NOW(3) FROM ord_order WHERE id = ?
                """).params(otherItem, numbers.next(), item).update();
        jdbc.sql("""
                UPDATE ord_order SET quantity = 2, goods_amount = 210, points_used = 10, points_amount = 10,
                    pay_amount = 220 WHERE merchant_id = ? AND level IN ('SHOP', 'PAY')
                """).param(merchant).update();
        jdbc.sql("UPDATE ord_after_sale SET refund_amount = 100 WHERE id = ?").param(sale).update();
        long other = reserve(otherItem, 100);
        request(owner, "reject", "缺少凭证", key()).andExpect(jsonPath("$.code").value(0));
        assertThat(reverse(shop)).isEqualTo("IN_PROGRESS");
        assertThat(reverse(otherItem)).isEqualTo("IN_PROGRESS");
        assertThat(reverse(item)).isEqualTo("NONE");
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?").param(other).query(String.class).single())
                .isEqualTo("PENDING_REVIEW");
        var progress = review().getShop();
        assertThat(progress.getPendingQuantity()).isOne();
        assertThat(progress.getPendingAmount()).isEqualTo(100);
        assertThat(progress.getPendingPoints()).isEqualTo(5);
    }

    @Test
    void competingKeysProduceOneAudit() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> compete(barrier));
            var second = pool.submit(() -> compete(barrier));
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 163003);
            assertAudit("REJECT", "PENDING_REVIEW", "拒绝");
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void failedAuditRollsBackRejectionAndRelease() throws Exception {
        long logId = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_order_operate_log
                    (id, merchant_id, order_id, level, operate_type, operator_type, created_at, updated_at)
                VALUES (?, ?, ?, 'SHOP', 'CREATE', 'CUSTOMER', NOW(3), NOW(3))
                """).params(logId, merchant, shop).update();
        doReturn(logId).when(ids).nextId();
        request(owner, "reject", "拒绝", key()).andExpect(jsonPath("$.code").value(163003));
        assertThat(jdbc.sql("SELECT status, reject_reason, reviewed_at FROM ord_after_sale WHERE id = ?")
                .param(sale).query().singleRow()).containsEntry("status", "PENDING_REVIEW")
                .containsEntry("reject_reason", null).containsEntry("reviewed_at", null);
        assertThat(reverse(shop)).isEqualTo("IN_PROGRESS");
        assertThat(reverse(item)).isEqualTo("IN_PROGRESS");
        assertThat(review().getShop().getPendingAmount()).isEqualTo(120);
    }

    private int compete(CyclicBarrier barrier) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        var response = request(owner, "reject", "拒绝", key()).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("code").asInt();
    }

    private void assertAudit(String event, String from, String reason) {
        var audit = jdbc.sql("""
                SELECT operator_type, operator_id, remark, from_content->>'$.status' AS previous_status,
                       to_content->>'$.status' AS next_status, to_content->>'$.afterSaleId' AS sale_id
                FROM ord_order_operate_log WHERE order_id = ? AND operate_type = ?
                """).params(shop, event).query().singleRow();
        assertThat(audit).containsEntry("operator_type", "STAFF").containsEntry("remark", reason)
                .containsEntry("operator_id", ensureStaff(merchant, "OWNER")).containsEntry("previous_status", from)
                .containsEntry("next_status", "REJECTED").containsEntry("sale_id", String.valueOf(sale));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE after_sale_id = ?")
                .param(sale).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
    }

    private AfterSaleReviewBO review() {
        return MerchantContext.callAs(merchant, () -> transactions.execute(transaction ->
                reviews.lockAndReview(shop, location, customer)));
    }

    private String reverse(long order) {
        return jdbc.sql("SELECT reverse_status FROM ord_order WHERE id = ?").param(order).query(String.class).single();
    }

    private long reserve(long itemId, long amount) {
        long id = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_after_sale (id, merchant_id, after_sale_no, shop_order_id, location_id, type,
                    status, reason, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', 'PENDING_REVIEW', '退货', ?, 5, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), shop, location, amount).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale_item (id, merchant_id, after_sale_id, item_order_id,
                    quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 100, 5, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, id, itemId).update();
        return id;
    }

    private ResultActions request(String token, String action, String reason, String key) throws Exception {
        return mvc.perform(post(PATH + action, sale).header("Authorization", token)
                .header("Idempotency-Key", key).contentType("application/json")
                .content("{\"reason\":\"" + reason + "\"}"));
    }

    private String key() {
        return UUID.randomUUID().toString();
    }
}
