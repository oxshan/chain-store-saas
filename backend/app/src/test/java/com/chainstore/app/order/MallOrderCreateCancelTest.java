package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.security.LoginUser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Timeout(40)
class MallOrderCreateCancelTest extends IntegrationTest {

    private static final AtomicLong MERCHANTS = new AtomicLong(11817000);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long otherMerchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long warehouse = store + 1;
    private final long pickupSku = store + 2;
    private final long expressSku = store + 3;
    private final long buyer = store + 4;
    private final long member = store + 5;
    private final long coupon = store + 6;
    private final HttpClient http = HttpClient.newHttpClient();
    private LocalDate date;
    private String shop;
    private String token;
    private String remainingItem;

    @LocalServerPort int port;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    @BeforeEach
    void setup() {
        shop = shopCode(merchant);
        token = tokens.issue(LoginUser.customer(buyer));
        date = LocalDate.now(clock).plusDays(2);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode='SHARED', pickup_enabled=1, express_enabled=1 WHERE id=?")
                .param(merchant).update();
        jdbc.sql("""
                INSERT INTO plat_merchant_setting (merchant_id, unpaid_cancel_minutes, created_at, updated_at)
                VALUES (?, 30, NOW(3), NOW(3))
                """).param(merchant).update();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '自提店', 'pickup', 1, 'ACTIVE', NOW(3), NOW(3)),
                       (?, ?, 'WAREHOUSE', 1, '总部仓', 'hq', 0, 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant, warehouse, merchant).update();
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, 1, NOW(3), NOW(3))
                """).params(store, merchant, store).update();
        product(pickupSku, "PICKUP_ONLY");
        product(expressSku, "EXPRESS_ONLY");
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 500, NOW(3), NOW(3), NOW(3))
                """).params(member, merchant, buyer).update();
    }

    @AfterEach
    void cleanup() {
        http.close();
        jdbc.sql("DELETE FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')").param(merchant).update();
        for (String table : List.of("sys_mq_outbox", "ord_order_operate_log", "ord_item_snapshot", "ord_cart_item",
                "inv_stock_ledger", "inv_sku_stock", "mbr_points_ledger", "mbr_member", "mkt_member_coupon",
                "mkt_coupon_template", "prd_sku", "prd_product", "store_pickup_slot_reservation",
                "store_pickup_slot_booking", "store_pickup_slot_rule", "store_location", "plat_merchant_setting")) {
            jdbc.sql("DELETE FROM " + table + " WHERE merchant_id=?").param(merchant).update();
        }
        jdbc.sql("DELETE FROM plat_merchant WHERE id IN (?,?)").params(merchant, otherMerchant).update();
    }

    @Test
    void onlyBuyerCanCancelAndRestorePickupCheckoutOnce() throws Exception {
        JsonNode order = checkout(20, 10, 170, "CREATED");
        String cancel = "/orders/" + order.get("payOrderId").asString() + "/cancel";
        assertState(order, "CREATED", 10);
        post(shop, tokens.issue(LoginUser.customer(buyer + 10)), cancel, "", 163001);
        post(shopCode(otherMerchant), token, cancel, "", 163001);
        assertState(order, "CREATED", 10);
        post(shop, token, cancel, "", 0);
        assertState(order, "CANCELED", 10);
        post(shop, token, cancel, "", 0);
        assertState(order, "CANCELED", 10);
    }

    @Test
    void zeroYuanPaidOrderRejectsCancelAndKeepsResources() throws Exception {
        JsonNode order = checkout(200, 0, 0, "PAID");
        assertThat(order.get("expiredAt").isNull()).isTrue();
        assertState(order, "PAID", 0);
        post(shop, token, "/orders/" + order.get("payOrderId").asString() + "/cancel", "", 162009);
        assertState(order, "PAID", 0);
    }

    private JsonNode checkout(int discount, int points, int amount, String status) throws Exception {
        issueCoupon(discount);
        String selected = add(pickupSku, 2);
        remainingItem = add(expressSku, 1);
        String fields = """
                "storeId":"%d","cartItemIds":["%s"],"fulfillmentType":"PICKUP",
                "memberCouponId":"%d","requestedPoints":%d
                """.formatted(store, selected, coupon, points);
        JsonNode totals = post(shop, token, "/orders/preview", "{" + fields + "}", 0).get("totals");
        assertThat(totals.get("goodsAmount").asInt()).isEqualTo(200);
        assertThat(totals.get("couponAmount").asInt()).isEqualTo(discount);
        assertThat(totals.get("pointsUsed").asInt()).isEqualTo(points);
        assertThat(totals.get("pointsAmount").asInt()).isEqualTo(points);
        assertThat(totals.get("payAmount").asInt()).isEqualTo(amount);
        JsonNode order = post(shop, token, "/orders", "{" + fields + """
                ,"pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00","clientExpectedPayAmount":%d}
                """.formatted(date, amount), 0);
        assertThat(order.get("status").asString()).isEqualTo(status);
        assertThat(order.get("payAmount")).isEqualTo(totals.get("payAmount"));
        assertThat(jdbc.sql("""
                SELECT level FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')
                    AND goods_amount=200 AND promotion_amount=? AND points_used=? AND points_amount=? AND pay_amount=?
                """).params(merchant, discount, points, points, amount).query(String.class).list())
                .containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        return order;
    }

    private void assertState(JsonNode order, String status, int points) {
        String payId = order.get("payOrderId").asString();
        String shopId = order.get("shopOrderId").asString();
        String shopNo = order.get("shopOrderNo").asString();
        boolean canceled = status.equals("CANCELED");
        boolean paid = status.equals("PAID");
        assertThat(jdbc.sql("""
                SELECT level FROM ord_order WHERE merchant_id=? AND customer_id=? AND status=?
                    AND cancel_reason <=> ? AND (cancel_time IS NOT NULL)=? AND (pay_time IS NOT NULL)=?
                    AND ((level='PAY' AND id=? AND order_no=?)
                      OR (level='SHOP' AND id=? AND order_no=? AND parent_order_id=? AND pickup_location_id=?)
                      OR (level='ITEM' AND parent_order_id=? AND sku_id=? AND quantity=2))
                """).params(merchant, buyer, status, canceled ? "BUYER_CANCEL" : null, canceled, paid,
                        payId, order.get("payOrderNo").asString(), shopId, shopNo, payId, store, shopId, pickupSku)
                .query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertLogs(status);
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE merchant_id=? AND location_id=? AND sku_id=?")
                .params(merchant, warehouse, pickupSku).query(Integer.class).single()).isEqualTo(canceled ? 5 : 3);
        assertThat(jdbc.sql("""
                SELECT CONCAT(biz_type, ':', change_qty) FROM inv_stock_ledger
                WHERE merchant_id=? AND location_id=? AND sku_id=? AND biz_no=?
                """).params(merchant, warehouse, pickupSku, shopNo).query(String.class).list())
                .containsExactlyInAnyOrderElementsOf(canceled ? List.of("ORDER_DEDUCT:-2", "ORDER_CANCEL_RETURN:2")
                        : List.of("ORDER_DEDUCT:-2"));
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE merchant_id=? AND id=?")
                .params(merchant, member).query(Integer.class).single()).isEqualTo(canceled ? 500 : 500 - points);
        List<String> expectedPointsLedger = points == 0 ? List.of()
                : canceled ? List.of("USE:-" + points, "USE_RETURN:" + points) : List.of("USE:-" + points);
        assertThat(jdbc.sql("""
                SELECT CONCAT(biz_type, ':', change_points) FROM mbr_points_ledger
                WHERE merchant_id=? AND member_id=? AND biz_no=?
                """).params(merchant, member, shopNo).query(String.class).list())
                .containsExactlyInAnyOrderElementsOf(expectedPointsLedger);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE merchant_id=? AND id=? AND shop_order_id <=> ?")
                .params(merchant, coupon, canceled ? null : shopId).query(String.class).single())
                .isEqualTo(canceled ? "UNUSED" : paid ? "USED" : "LOCKED");
        assertThat(jdbc.sql("""
                SELECT booked FROM store_pickup_slot_booking WHERE merchant_id=? AND location_id=? AND slot_date=?
                    AND slot_start='10:00' AND capacity=1
                """).params(merchant, store, date).query(Integer.class).single()).isEqualTo(canceled ? 0 : 1);
        assertThat(jdbc.sql("""
                SELECT status FROM store_pickup_slot_reservation WHERE merchant_id=? AND location_id=? AND slot_date=?
                    AND slot_start='10:00' AND biz_no=?
                """).params(merchant, store, date, shopNo).query(String.class).single())
                .isEqualTo(canceled ? "RELEASED" : "RESERVED");
        assertThat(jdbc.sql("SELECT id FROM ord_cart_item WHERE merchant_id=? AND customer_id=?")
                .params(merchant, buyer).query(String.class).list()).containsExactly(remainingItem);
    }

    private void assertLogs(String status) {
        List<String> expected = switch (status) {
            case "CREATED" -> List.of("CUSTOMER:" + buyer + ":->CREATED");
            case "CANCELED" -> List.of("CUSTOMER:" + buyer + ":->CREATED", "CUSTOMER:" + buyer + ":CREATED->CANCELED");
            case "PAID" -> List.of("CUSTOMER:" + buyer + ":->CREATED", "SYSTEM:0:CREATED->PAID");
            default -> throw new IllegalArgumentException(status);
        };
        for (String level : List.of("PAY", "SHOP", "ITEM")) {
            var transitions = jdbc.sql("""
                    SELECT CONCAT(log.operator_type, ':', IFNULL(log.operator_id, 0), ':',
                        IFNULL(log.from_content->>'$.status',''), '->', log.to_content->>'$.status')
                    FROM ord_order_operate_log log JOIN ord_order ord
                      ON ord.merchant_id=log.merchant_id AND ord.id=log.order_id AND ord.level=log.level
                    WHERE ord.merchant_id=? AND ord.level=? AND log.operate_type='STATUS_CHANGE'
                    """).params(merchant, level).query(String.class).list();
            assertThat(transitions).as(level).containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    private String add(long sku, int quantity) throws Exception {
        post(shop, token, "/cart/items", """
                {"storeId":"%d","hqSkuId":"%d","qty":%d}
                """.formatted(store, sku, quantity), 0);
        return jdbc.sql("SELECT id FROM ord_cart_item WHERE merchant_id=? AND customer_id=? AND hq_sku_id=?")
                .params(merchant, buyer, sku).query(String.class).single();
    }

    private JsonNode post(String shopCode, String auth, String path, String body, int code) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mall/v1/" + shopCode + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + auth).header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Idempotency-Replayed")).isEmpty();
        JsonNode payload = json.readTree(response.body());
        assertThat(payload.get("code").asInt()).as(path + response.body()).isEqualTo(code);
        return payload.get("data");
    }

    private void product(long id, String fulfillment) {
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id, title,
                    image_keys, detail_html, fulfillment_type, presale_lead_minutes, freight_template_id, status, created_at, updated_at)
                VALUES (?, ?, 'HQ', 0, 0, 1, '蛋糕', '[]', '', ?, 60, ?, 'ON_SALE', NOW(3), NOW(3))
                """).params(id, merchant, fulfillment, store).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                    spec_json, spec_text, price, status, created_at, updated_at)
                VALUES (?, ?, ?, 'HQ', 0, 0, '{"尺寸":"6寸"}', '6寸', 100, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchant, id).update();
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 5, NOW(3), NOW(3))
                """).params(id, merchant, warehouse, id).update();
    }

    private void issueCoupon(int discount) {
        jdbc.sql("""
                INSERT INTO mkt_coupon_template (id, merchant_id, name, type, threshold_amount, discount_amount,
                    store_scope, product_scope, valid_type, valid_days, total_qty, issued_qty, per_customer_limit,
                    status, created_at, updated_at)
                VALUES (?, ?, '抵扣券', 'AMOUNT_OFF', 0, ?, 'ALL', 'ALL', 'RELATIVE', 10, 1, 1, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(coupon, merchant, discount).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2020-01-01', '2099-01-01', NOW(3), NOW(3))
                """).params(coupon, merchant, coupon, buyer, member).update();
    }
}
