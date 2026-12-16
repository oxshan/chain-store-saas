package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@Timeout(60)
class AfterSaleQueryIntegrationTest extends IntegrationTest {
    private static final String MERCHANT = "/api/merchant/v1/after-sales";
    private final long merchant = ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
    private final long customer = merchant + 1;
    private final long location = merchant + 2;

    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired JsonMapper json;
    @Autowired ShipmentApi shipments;

    @AfterEach
    void cleanup() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchant).update();
    }

    @Test
    void mallPagesAreBoundToVisibleShopOrdersAndBuyer() throws Exception {
        String mall = "/api/mall/v1/" + shopCode(merchant) + "/after-sales";
        String buyer = customerToken(customer);
        var first = sale(location, customer, true, "PENDING_REVIEW");
        var last = sale(location, customer, true, "PENDING_RETURN");
        var hidden = sale(location, customer, false, "CANCELLED");
        var other = sale(location, customer + 1, true, "PENDING_REVIEW");
        var page = read(mall + "?pageSize=1", buyer)
                .andExpect(jsonPath("$.data.list[0].id").value(String.valueOf(last.id())))
                .andExpect(jsonPath("$.data.hasMore").value(true)).andReturn();
        String cursor = json.readTree(page.getResponse().getContentAsByteArray()).at("/data/nextCursor").asString();
        read(mall + "?cursor=invalid", buyer).andExpect(jsonPath("$.code").value(100006));
        read(mall + "?pageSize=1&cursor=" + cursor, buyer)
                .andExpect(jsonPath("$.data.list[0].id").value(String.valueOf(first.id())))
                .andExpect(jsonPath("$.data.hasMore").value(false));
        read(mall + "?status=PENDING_RETURN&afterSaleNo=" + last.number(), buyer)
                .andExpect(jsonPath("$.data.list.length()").value(1));
        read(mall + "/" + last.id(), buyer)
                .andExpect(jsonPath("$.data.allowedActions[0]").value("RETURN_SHIPMENT"))
                .andExpect(jsonPath("$.data.summary.refundAmount").value(120))
                .andExpect(jsonPath("$.data.refundFreightAmount").value(20))
                .andExpect(jsonPath("$.data.items[0].refundAmount").value(100))
                .andExpect(jsonPath("$.data.items[0].refundPoints").value(5));
        for (var denied : List.of(hidden, other)) {
            read(mall + "/" + denied.id() + "?customerId=" + (customer + 1), buyer)
                    .andExpect(jsonPath("$.code").value(163001));
        }
        read("/api/mall/v1/" + shopCode(merchant + 100) + "/after-sales/" + first.id(), buyer)
                .andExpect(jsonPath("$.code").value(163001));
        read(MERCHANT + "/" + hidden.id(), merchantToken(merchant)).andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void merchantScopesApplyToCountsPagesAndDetails() throws Exception {
        var own = sale(location, customer, true, "PENDING_REVIEW");
        var other = sale(location + 1, customer, true, "PENDING_REVIEW");
        sale(location, customer, true, "PENDING_RETURN");
        String owner = merchantToken(merchant);
        String manager = merchantToken(merchant, "STORE_MANAGER");
        read(MERCHANT, manager).andExpect(jsonPath("$.data.total").value(0));
        long staff = ensureStaff(merchant, "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, staff, location).update();
        read(MERCHANT + "?status=PENDING_REVIEW&pageSize=1&pageNo=2", owner)
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].id").value(String.valueOf(own.id())));
        read(MERCHANT + "?orderNo=" + own.orderNo(), merchantToken(merchant, "ADMIN"))
                .andExpect(jsonPath("$.data.total").value(1));
        read(MERCHANT + "?status=PENDING_REVIEW", manager)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].afterSaleNo").value(own.number()));
        read(MERCHANT + "?locationId=" + (location + 1), manager).andExpect(jsonPath("$.data.total").value(0));
        read(MERCHANT + "?storeId=" + location, owner).andExpect(jsonPath("$.data.total").value(2));
        read(MERCHANT + "?storeId=" + location + "&locationId=" + (location + 1), owner)
                .andExpect(jsonPath("$.data.total").value(0));
        read(MERCHANT + "?sort=unsupported,asc", owner).andExpect(jsonPath("$.code").value(100005));
        mvc.perform(get(MERCHANT).param("storeId", String.valueOf(location + 1)).header("Authorization", manager))
                .andExpect(status().isForbidden());
        read(MERCHANT + "/" + own.id(), manager).andExpect(jsonPath("$.data.allowedActions[0]").value("APPROVE"));
        read(MERCHANT + "/" + other.id(), manager).andExpect(jsonPath("$.code").value(163001));
        String foreign = merchantToken(merchant + 100);
        read(MERCHANT + "?merchantId=" + merchant, foreign).andExpect(jsonPath("$.data.total").value(0));
        read(MERCHANT + "/" + own.id(), foreign).andExpect(jsonPath("$.code").value(163001));
        for (String path : List.of(MERCHANT, MERCHANT + "/" + own.id())) {
            mvc.perform(get(path).header("Authorization", merchantToken(merchant, "CLERK")))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void readsOnlyMatchingStoredReturnTracesAndRejectsMismatches() throws Exception {
        var sale = sale(location, customer, true, "PENDING_RETURN");
        String waybill = "SF" + sale.id();
        String mall = "/api/mall/v1/" + shopCode(merchant) + "/after-sales/" + sale.id();
        String buyer = customerToken(customer);
        mvc.perform(post(mall + "/return-shipment").header("Authorization", buyer)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                        .content("""
                                {"companyCode":"sf","waybillNo":"%s"}
                                """.formatted(waybill)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        var shipment = MerchantContext.callAs(merchant,
                () -> shipments.findReturnShipment(sale.shop(), sale.id())).orElseThrow();
        assertThat(shipment.getCompanyCode()).isEqualTo("SF");
        assertThat(jdbc.sql("SELECT return_company_code FROM ord_after_sale WHERE id = ?")
                .param(sale.id()).query(String.class).single()).isEqualTo("sf");
        jdbc.sql("""
                INSERT INTO ful_shipment_trace
                    (id, merchant_id, shipment_id, trace_time, context, trace_hash, created_at, updated_at)
                VALUES (?, ?, ?, NOW(3), '寄回在途', MD5('寄回在途'), NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, shipment.getId()).update();
        int before = messages();
        String owner = merchantToken(merchant);
        String path = MERCHANT + "/" + sale.id();
        long rejected = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_after_sale (id, merchant_id, after_sale_no, shop_order_id, location_id, type,
                    status, reason, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', 'REJECTED', '已拒绝', 120, 5, NOW(3), NOW(3))
                """).params(rejected, merchant, numbers.next(), sale.shop(), location).update();
        insertLine(rejected, sale.item());
        read(MERCHANT + "/" + rejected, owner).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.returnShipment").isEmpty())
                .andExpect(jsonPath("$.data.allowedActions").isEmpty());
        read(path, owner).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.returnShipment.traces[0].context").value("寄回在途"))
                .andExpect(jsonPath("$.data.allowedActions[0]").value("CONFIRM_RECEIPT"));
        read(mall, buyer).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.returnShipment.waybillNo").value(waybill))
                .andExpect(jsonPath("$.data.returnShipment.traces[0].context").value("寄回在途"))
                .andExpect(jsonPath("$.data.allowedActions").isEmpty());
        assertThat(messages()).isEqualTo(before);
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?").param(sale.id())
                .query(String.class).single()).isEqualTo("PENDING_RECEIVE");
        jdbc.sql("UPDATE ord_after_sale SET return_company_code = 'OTHER' WHERE id = ?").param(sale.id()).update();
        read(path, owner).andExpect(jsonPath("$.code").value(163003));
        read(mall, buyer).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET return_company_code = 'sf', return_waybill_no = ? WHERE id = ?")
                .params("sf" + sale.id(), sale.id()).update();
        read(path, owner).andExpect(jsonPath("$.code").value(163003));
        read(mall, buyer).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET return_waybill_no = ? WHERE id = ?").params(waybill, sale.id()).update();
        jdbc.sql("UPDATE ful_shipment SET after_sale_id = ? WHERE id = ?").params(ids.nextId(), shipment.getId()).update();
        read(mall, buyer).andExpect(jsonPath("$.code").value(163003));
        read(path, owner).andExpect(jsonPath("$.code").value(163003))
                .andExpect(jsonPath("$.data.returnShipment").doesNotExist());
    }

    @Test
    void rejectsLinesFromAnotherOrderAndInconsistentTotals() throws Exception {
        var first = sale(location, customer, true, "PENDING_REVIEW");
        var other = sale(location, customer, true, "PENDING_REVIEW");
        String owner = merchantToken(merchant);
        jdbc.sql("UPDATE ord_after_sale_item SET item_order_id = ? WHERE after_sale_id = ?")
                .params(other.item(), first.id()).update();
        read(MERCHANT + "/" + first.id(), owner).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET refund_amount = 101 WHERE id = ?").param(other.id()).update();
        read(MERCHANT + "?afterSaleNo=" + other.number(), owner).andExpect(jsonPath("$.code").value(163003));
    }

    private int messages() {
        return jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ?").param(merchant)
                .query(Integer.class).single();
    }

    private ResultActions read(String path, String token) throws Exception {
        return mvc.perform(get(path).header("Authorization", token)).andExpect(status().isOk());
    }

    private String customerToken(long buyer) {
        return "Bearer " + tokens.issue(LoginUser.customer(buyer));
    }

    private Fixture sale(long store, long buyer, boolean visible, String status) {
        var fixture = new Fixture(ids.nextId(), ids.nextId(), ids.nextId(), numbers.next(), numbers.next());
        long pay = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, quantity, goods_amount, promotion_amount, points_used,
                    points_amount, freight_amount, pay_amount, status, visible, reverse_status,
                    refunded_quantity, refunded_amount, created_at, updated_at)
                VALUES (?, ?, ?, 'PAY', NULL, NULL, ?, 1, NULL, 1, 105, 0, 5, 5, 20, 120,
                        'SHIPPED', 1, NULL, NULL, NULL, NOW(3), NOW(3)),
                       (?, ?, ?, 'SHOP', ?, ?, ?, 1, ?, 1, 105, 0, 5, 5, 20, 120,
                        'SHIPPED', ?, 'IN_PROGRESS', NULL, NULL, NOW(3), NOW(3)),
                       (?, ?, ?, 'ITEM', ?, ?, ?, 1, ?, 1, 105, 0, 5, 5, NULL, 100,
                        'SHIPPED', NULL, 'IN_PROGRESS', 0, 0, NOW(3), NOW(3))
                """).params(pay, merchant, numbers.next(), buyer,
                fixture.shop(), merchant, fixture.orderNo(), pay, pay, buyer, store, visible,
                fixture.item(), merchant, numbers.next(), fixture.shop(), pay, buyer, store).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale (id, merchant_id, after_sale_no, shop_order_id, location_id, type,
                    status, reason, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', ?, '退货', 120, 5, NOW(3), NOW(3))
                """).params(fixture.id(), merchant, fixture.number(), fixture.shop(), store, status).update();
        insertLine(fixture.id(), fixture.item());
        return fixture;
    }

    private void insertLine(long saleId, long itemId) {
        jdbc.sql("""
                INSERT INTO ord_after_sale_item (id, merchant_id, after_sale_id, item_order_id,
                    quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 100, 5, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, saleId, itemId).update();
    }

    private record Fixture(long id, long shop, long item, String number, String orderNo) {
    }
}
