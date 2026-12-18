package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.payment.api.PaymentChannel;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(60)
class AfterSaleApproveIntegrationTest extends IntegrationTest {

    private final long merchant = ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
    private final long location = merchant + 1;
    private final long customer = merchant + 2;

    @Autowired JdbcClient jdbc;
    @MockitoSpyBean SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired OrderAfterSaleService reviews;
    @Autowired TransactionTemplate transactions;
    @Autowired JsonMapper json;
    @MockitoBean PaymentChannel channel;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();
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

    @AfterEach
    void cleanup() {
        verifyNoInteractions(channel);
        http.close();
    }

    @Test
    void approvesPendingReturnPreservesQuotasAndReplaysIdempotently() throws Exception {
        String key = key();
        String rawAddress = "  上海市浦东新区张江高科技园区 88 号售后仓  ";
        String expectedAddress = rawAddress.strip();

        var first = approve(owner, sale, rawAddress, key);
        assertCode(first, 0);
        var replay = approve(owner, sale, rawAddress, key);
        assertCode(replay, 0);
        assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertCode(approve(owner, sale, "变更地址", key()), 163003);

        var row = jdbc.sql("""
                SELECT status, reviewed_by, reviewed_at, updated_by, updated_at, reject_reason, refunded_at
                FROM ord_after_sale WHERE id = ?
                """).param(sale).query().singleRow();
        long ownerId = ensureStaff(merchant, "OWNER");
        assertThat(row)
                .containsEntry("status", "PENDING_RETURN")
                .containsEntry("reviewed_by", ownerId)
                .containsEntry("reviewed_at", row.get("updated_at"))
                .containsEntry("updated_by", ownerId)
                .containsEntry("reject_reason", null)
                .containsEntry("refunded_at", null);
        assertThat(row.get("reviewed_at")).isNotNull();

        assertAudit(ownerId, expectedAddress);
        assertThat(reverse(shop)).isEqualTo("IN_PROGRESS");
        assertThat(reverse(item)).isEqualTo("IN_PROGRESS");
        var progress = review();
        assertThat(progress.getPendingFreightAmount()).isEqualTo(20);
        assertThat(progress.getShop().getPendingQuantity()).isOne();
        assertThat(progress.getShop().getPendingAmount()).isEqualTo(120);
        assertThat(progress.getShop().getPendingPoints()).isEqualTo(5);
        assertThat(progress.getShop().getRefundedAmount()).isZero();

        try {
            var returnResponse = postRaw(
                    "/api/mall/v1/" + shopCode(merchant) + "/after-sales/" + sale + "/return-shipment",
                    "Bearer " + tokens.issue(LoginUser.customer(customer)), key(),
                    "{\"companyCode\":\"SF\",\"waybillNo\":\"SF" + sale + "\"}");
            assertCode(returnResponse, 0);
        } finally {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchant).update();
        }
    }

    @Test
    void acceptsMaxLength255ReturnAddressAndAllowsAssignedStoreManager() throws Exception {
        String manager = merchantToken(merchant, "STORE_MANAGER");
        long managerId = ensureStaff(merchant, "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, managerId, location).update();

        String maxAddress = "址".repeat(255);
        assertCode(approve(manager, sale, maxAddress, key()), 0);
        assertAudit(managerId, maxAddress);
    }

    @Test
    void enforcesPermissionScopeValidationAndState() throws Exception {
        assertThat(postRaw(approvePath(sale), null, key(), body("退货地址")).statusCode()).isEqualTo(401);
        assertThat(approve(merchantToken(merchant, "CLERK"), sale, "退货地址", key()).statusCode()).isEqualTo(403);

        String manager = merchantToken(merchant, "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, ensureStaff(merchant, "STORE_MANAGER"), location + 1).update();
        assertCode(approve(manager, sale, "退货地址", key()), 163001);
        assertCode(approve(merchantToken(merchant + 100), sale, "退货地址", key()), 163001);
        assertCode(approve(owner, ids.nextId(), "退货地址", key()), 163001);

        assertCode(postRaw(approvePath(sale), owner, null, body("退货地址")), 100003);
        assertCode(postRaw(approvePath(sale), owner, key(), "{}"), 100001);
        for (String invalid : List.of("", "   ", "\t\n ", "址".repeat(256), "址".repeat(501))) {
            assertCode(approve(owner, sale, invalid, key()), 100001);
        }

        for (String status : List.of("PENDING_RETURN", "PENDING_RECEIVE", "REFUNDING", "REFUNDED", "REJECTED",
                "CANCELLED")) {
            jdbc.sql("UPDATE ord_after_sale SET status = ? WHERE id = ?").params(status, sale).update();
            assertCode(approve(owner, sale, "退货地址", key()), 163003);
        }

        for (String status : List.of("PENDING_REVIEW", "REFUNDING")) {
            jdbc.sql("UPDATE ord_after_sale SET type = 'REFUND_ONLY', status = ? WHERE id = ?")
                    .params(status, sale).update();
            assertCode(approve(owner, sale, "退货地址", key()), 163003);
        }

        assertThat(reverse(item)).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ?")
                .param(shop).query(Integer.class).single()).isZero();
    }

    @Test
    void competingKeysProduceExactlyOneApproval() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> compete(barrier));
            var second = pool.submit(() -> compete(barrier));
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 163003);
            assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                    .param(sale).query(String.class).single()).isEqualTo("PENDING_RETURN");
            assertAudit(ensureStaff(merchant, "OWNER"), "上海市浦东新区售后仓");
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void failedAuditRollsBackApproval() throws Exception {
        long logId = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_order_operate_log
                    (id, merchant_id, order_id, level, operate_type, operator_type, created_at, updated_at)
                VALUES (?, ?, ?, 'SHOP', 'CREATE', 'CUSTOMER', NOW(3), NOW(3))
                """).params(logId, merchant, shop).update();
        doReturn(logId).when(ids).nextId();

        assertCode(approve(owner, sale, "退货地址", key()), 163003);

        assertThat(jdbc.sql("SELECT status, reviewed_by, reviewed_at FROM ord_after_sale WHERE id = ?")
                .param(sale).query().singleRow())
                .containsEntry("status", "PENDING_REVIEW")
                .containsEntry("reviewed_by", null)
                .containsEntry("reviewed_at", null);
        assertThat(reverse(shop)).isEqualTo("IN_PROGRESS");
        assertThat(reverse(item)).isEqualTo("IN_PROGRESS");
        assertThat(review().getShop().getPendingAmount()).isEqualTo(120);
    }

    private int compete(CyclicBarrier barrier) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        var response = approve(owner, sale, "上海市浦东新区售后仓", key());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).get("code").asInt();
    }

    private void assertAudit(long staffId, String returnAddress) {
        var audit = jdbc.sql("""
                SELECT operator_type, operator_id, remark, from_content->>'$.status' AS previous_status,
                       to_content->>'$.status' AS next_status, to_content->>'$.afterSaleId' AS sale_id
                FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'APPROVE'
                """).param(shop).query().singleRow();
        assertThat(audit)
                .containsEntry("operator_type", "STAFF")
                .containsEntry("operator_id", staffId)
                .containsEntry("remark", returnAddress)
                .containsEntry("previous_status", "PENDING_REVIEW")
                .containsEntry("next_status", "PENDING_RETURN")
                .containsEntry("sale_id", String.valueOf(sale));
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

    private HttpResponse<String> approve(String token, long afterSaleId, String returnAddress, String idempotencyKey)
            throws Exception {
        return postRaw(approvePath(afterSaleId), token, idempotencyKey, body(returnAddress));
    }

    private HttpResponse<String> postRaw(String path, String token, String idempotencyKey, String payload)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload));
        if (token != null) {
            builder.header("Authorization", token);
        }
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertCode(HttpResponse<String> response, int expectedCode) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("code").asInt()).as(response.body()).isEqualTo(expectedCode);
    }

    private String approvePath(long afterSaleId) {
        return "/api/merchant/v1/after-sales/" + afterSaleId + "/approve";
    }

    private String body(String returnAddress) {
        return json.writeValueAsString(Map.of("returnAddress", returnAddress));
    }

    private String key() {
        return UUID.randomUUID().toString();
    }
}
