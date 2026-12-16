package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.tenant.MerchantContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Timeout(40)
class MallOrderCreateTest extends CustomerTestSupport {

    private static final AtomicLong MERCHANTS = new AtomicLong(11812000);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long warehouse = store + 1;
    private final long sku = store + 2;
    private final long member = store + 3;
    private final long coupon = store + 4;
    private final HttpClient http = HttpClient.newHttpClient();
    private String shop;
    private Session customer;
    private LocalDate date;

    @LocalServerPort int port;
    @Autowired TransactionTemplate transactions;
    @Autowired MqOutbox outbox;
    @MockitoSpyBean OrderNoGenerator numbers;

    @BeforeEach
    void setup() throws Exception {
        shop = createShop(merchant, "ACTIVE");
        customer = login(shop, newPhone());
        date = LocalDate.now(clock).plusDays(2);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode='SHARED', pickup_enabled=1, express_enabled=1 WHERE id=?")
                .param(merchant).update();
        jdbc.sql("""
                INSERT INTO plat_merchant_setting (merchant_id, unpaid_cancel_minutes, created_at, updated_at)
                VALUES (?, 37, NOW(3), NOW(3))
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
        product(sku, "BOTH");
    }

    @AfterEach
    void cleanup() {
        http.close();
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id=?").param(merchant).update();
    }

    @Test
    void expressUsesOwnedAddressAndPreviewAmountsReplaysOnlyForSameCallerAndShop() throws Exception {
        discounts(20);
        jdbc.sql("""
                INSERT INTO ful_freight_template (id, merchant_id, name, charge_type, created_at, updated_at)
                VALUES (?, ?, '快递', 'BY_PIECE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        jdbc.sql("""
                INSERT INTO ful_freight_rule (id, merchant_id, template_id, region_codes, is_default,
                    first_unit, first_fee, additional_unit, additional_fee, created_at, updated_at)
                VALUES (?, ?, ?, '["310000"]', 0, 1, 100, 1, 10, NOW(3), NOW(3))
                """).params(store, merchant, store).update();
        jdbc.sql("""
                INSERT INTO mkt_full_reduction (id, merchant_id, name, tiers, store_scope, product_scope,
                    start_at, end_at, status, created_at, updated_at)
                VALUES (?, ?, '满减', '[{"threshold":200,"reduce":10}]', 'ALL', 'ALL',
                    '2020-01-01', '2099-01-01', 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        String address = data(mvc.perform(post(mall(shop, "/addresses")).header("Authorization", customer.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"receiverName":"林女士","receiverPhone":"13800138000","provinceCode":"310000",
                         "cityCode":"310100","districtCode":"310106","detail":"南京西路 1 号"}
                        """)).andExpect(jsonPath("$.code").value(0)).andReturn()).get("id").asString();
        String fields = """
                "storeId":"%d","fulfillmentType":"EXPRESS","items":[{"hqSkuId":"%d","qty":2}],
                "memberCouponId":"%d","requestedPoints":10
                """.formatted(store, sku, coupon);
        JsonNode preview = data(mvc.perform(post(mall(shop, "/orders/preview")).header("Authorization", customer.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{" + fields + ",\"provinceCode\":\"310000\"}"))
                .andExpect(jsonPath("$.code").value(0)).andReturn());
        String body = "{" + fields + """
                ,"addressId":"%s","provinceCode":"110000","clientExpectedPayAmount":0,
                "customerId":"1","merchantId":"2","memberId":"3","buyerRemark":"小心轻放"}
                """.formatted(address);
        String key = UUID.randomUUID().toString();
        JsonNode result = response(send(shop, customer.bearer(), key, body), 0);
        var replay = send(shop, customer.bearer(), key, body);
        assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(response(replay, 0)).isEqualTo(result);
        assertThat(result.get("status").asString()).isEqualTo("CREATED");
        assertThat(result.get("payAmount")).isEqualTo(preview.at("/totals/payAmount"));
        assertThat(result.get("payAmount").asInt()).isEqualTo(270);
        assertThat(result.get("payOrderId").isString()).isTrue();
        assertThat(result.get("shopOrderId").isString()).isTrue();
        assertThat(result.get("payOrderNo").asString()).matches("[0-9]{18}");
        assertThat(result.get("shopOrderNo").asString()).matches("[0-9]{18}").isNotEqualTo(result.get("payOrderNo").asString());
        assertThat(jdbc.sql("""
                SELECT pay_amount FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')
                    AND customer_id=? AND member_id=? ORDER BY pay_amount
                """).params(merchant, customer.customerId(), member).query(Integer.class).list()).containsExactly(160, 270, 270);
        LocalDateTime expiry = jdbc.sql("""
                SELECT expired_at FROM ord_order WHERE merchant_id=? AND level='PAY' AND id=? AND order_no=?
                    AND expired_at=DATE_ADD(created_at, INTERVAL 37 MINUTE)
                """).params(merchant, result.get("payOrderId").asString(), result.get("payOrderNo").asString())
                .query(LocalDateTime.class).single();
        assertThat(OffsetDateTime.parse(result.get("expiredAt").asString()).toLocalDateTime())
                .isEqualTo(expiry.truncatedTo(ChronoUnit.SECONDS));
        assertThat(jdbc.sql("""
                SELECT deliver_at FROM sys_mq_outbox WHERE merchant_id=? AND msg_key=?
                """).params(merchant, "order-unpaid-timeout:" + result.get("payOrderNo").asString())
                .query(LocalDateTime.class).single()).isEqualTo(expiry);
        assertThat(jdbc.sql("""
                SELECT buyer_remark FROM ord_order WHERE merchant_id=? AND level='SHOP' AND id=? AND order_no=?
                    AND expected_ship_date=DATE(DATE_ADD(created_at, INTERVAL 60 MINUTE)) AND expired_at=?
                """).params(merchant, result.get("shopOrderId").asString(), result.get("shopOrderNo").asString(), expiry)
                .query(String.class).single()).isEqualTo("小心轻放");
        assertThat(jdbc.sql("SELECT province_code FROM ord_order_address WHERE merchant_id=? AND order_id=?")
                .params(merchant, result.get("shopOrderId").asString()).query(String.class).single()).isEqualTo("310000");
        assertThat(jdbc.sql("SELECT shop_order_id FROM mkt_member_coupon WHERE id=? AND status='LOCKED'")
                .param(coupon).query(String.class).single()).isEqualTo(result.get("shopOrderId").asString());
        for (String table : List.of("inv_stock_ledger", "mbr_points_ledger")) {
            assertThat(jdbc.sql("SELECT biz_no FROM " + table + " WHERE merchant_id=?").param(merchant)
                    .query(String.class).single()).isEqualTo(result.get("shopOrderNo").asString());
        }
        assertThat(events()).containsExactly("order-unpaid-timeout");
        response(send(shop, login(shop, newPhone()).bearer(), key, body), 160002);
        response(send(createShop(MERCHANTS.incrementAndGet(), "ACTIVE"), customer.bearer(), key, body), 133001);
    }

    @Test
    void freePickupUsesCouponAndSelectedCartSubsetAndPublishesOnlyPaid() throws Exception {
        discounts(100);
        product(sku + 10, "EXPRESS_ONLY");
        String selected = add(sku);
        add(sku + 10);
        JsonNode result = create(pickup(selected), 0);
        assertThat(result.get("payAmount").asInt()).isZero();
        assertThat(result.get("status").asString()).isEqualTo("PAID");
        assertThat(result.get("expiredAt").isNull()).isTrue();
        assertThat(jdbc.sql("""
                SELECT level FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')
                    AND status='PAID' AND pay_time=created_at AND expired_at IS NULL
                """).param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertThat(jdbc.sql("""
                SELECT pickup_date FROM ord_order WHERE merchant_id=? AND level='SHOP' AND pickup_location_id=?
                    AND location_id=? AND pickup_slot_start='10:00' AND pickup_slot_end='11:00'
                """).params(merchant, store, warehouse).query(LocalDate.class).single()).isEqualTo(date);
        assertThat(jdbc.sql("SELECT biz_no FROM store_pickup_slot_reservation WHERE location_id=? AND status='RESERVED'")
                .param(store).query(String.class).single()).isEqualTo(result.get("shopOrderNo").asString());
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id=?").param(coupon).query(String.class).single())
                .isEqualTo("USED");
        assertThat(jdbc.sql("SELECT hq_sku_id FROM ord_cart_item WHERE merchant_id=?").param(merchant)
                .query(Long.class).single()).isEqualTo(sku + 10);
        assertThat(events()).containsExactly("order-paid");
    }

    @ParameterizedTest
    @ValueSource(ints = {20, 100})
    void duplicateOutboxKeyAtFinalStepRollsBackEntireCheckout(int discount) throws Exception {
        discounts(discount);
        String selected = add(sku);
        String payNo = numbers.next();
        doReturn(payNo).doCallRealMethod().when(numbers).next();
        String topic = discount == 100 ? "order-paid" : "order-unpaid-timeout";
        MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction ->
                assertThat(outbox.publish(topic, null, topic + ":" + payNo, List.of())).isTrue()));
        create(pickup(selected), 163003);
        assertThat(events()).containsExactly(topic);
        assertNoOrders();
        for (String table : List.of("store_pickup_slot_reservation", "store_pickup_slot_booking", "mbr_points_ledger",
                "inv_stock_ledger", "ord_item_snapshot", "ord_order_operate_log")) {
            assertThat(jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE merchant_id=?").param(merchant)
                    .query(Integer.class).single()).as(table).isZero();
        }
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE sku_id=?").param(sku).query(Integer.class).single())
                .isEqualTo(3);
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id=?").param(member).query(Integer.class).single())
                .isEqualTo(500);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id=?").param(coupon).query(String.class).single())
                .isEqualTo("UNUSED");
        assertThat(jdbc.sql("SELECT id FROM ord_cart_item WHERE merchant_id=?").param(merchant).query(String.class).single())
                .isEqualTo(selected);
    }

    @Test
    void authenticatesValidatesAndRejectsForeignCartStoreAndMixedFulfillment() throws Exception {
        String selected = add(sku);
        String body = pickup(selected);
        String key = UUID.randomUUID().toString();
        assertThat(send(shop, null, key, body).statusCode()).isEqualTo(401);
        assertThat(send(shop, merchantToken(merchant), key, body).statusCode()).isEqualTo(401);
        response(send(shop, customer.bearer(), null, body), 100003);
        response(send(shop, login(shop, newPhone()).bearer(), key, body), 163002);
        create("{}", 100001);
        create(body.replace("\"" + store + "\"", "\"" + warehouse + "\""), 133001);
        product(sku + 10, "PICKUP_ONLY");
        product(sku + 20, "EXPRESS_ONLY");
        create(body.replace("\"" + selected + "\"", "\"" + add(sku + 10) + "\",\"" + add(sku + 20) + "\""), 162003);
        assertNoOrders();
    }

    @Test
    void concurrentSameKeyCreatesOneOrderAndOneBooking() throws Exception {
        String body = directPickup();
        String key = UUID.randomUUID().toString();
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<HttpResponse<String>> submit = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return send(shop, customer.bearer(), key, body);
        };
        try {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            var results = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            JsonNode saved = response(send(shop, customer.bearer(), key, body), 0);
            int created = 0;
            for (var result : results) {
                if (json.readTree(result.body()).get("code").asInt() == 103002) {
                    response(result, 103002);
                } else {
                    assertThat(response(result, 0)).isEqualTo(saved);
                    if (result.headers().firstValue("Idempotency-Replayed").isEmpty()) {
                        created++;
                    }
                }
            }
            assertThat(created).isOne();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.sql("SELECT level FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')")
                .param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id=?")
                .param(merchant).query(Integer.class).single()).isOne();
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE sku_id=?").param(sku).query(Integer.class).single())
                .isEqualTo(2);
        assertThat(events()).containsExactly("order-unpaid-timeout");
    }

    @Test
    void rechecksStockAndSlotAndCreatesMembershipOnlyOnSuccess() throws Exception {
        String body = directPickup();
        create(body.replace("11:00", "11:30"), 162014);
        create(body.replace("10:00", "10:01"), 162014);
        create(body.replace(date.toString(), date.minusDays(3).toString()), 162006);
        create(body.replace("\"qty\":1", "\"qty\":4"), 162002);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id=?").param(merchant)
                .query(Integer.class).single()).isZero();
        assertNoOrders();
        create(body, 0);
        create(body, 132003);
        assertThat(jdbc.sql("SELECT customer_id FROM mbr_member WHERE merchant_id=?").param(merchant)
                .query(Long.class).single()).isEqualTo(customer.customerId());
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE sku_id=?").param(sku).query(Integer.class).single())
                .isEqualTo(2);
    }

    private String directPickup() {
        return """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(store, sku, date);
    }

    private void assertNoOrders() {
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')")
                .param(merchant).query(Integer.class).single()).isZero();
    }

    private List<String> events() {
        return jdbc.sql("SELECT topic FROM sys_mq_outbox WHERE merchant_id=? AND topic IN ('order-paid','order-unpaid-timeout')")
                .param(merchant).query(String.class).list();
    }

    private String add(long product) throws Exception {
        mvc.perform(post(mall(shop, "/cart/items")).header("Authorization", customer.bearer())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"storeId\":\"" + store + "\",\"hqSkuId\":\"" + product + "\",\"qty\":1}"))
                .andExpect(jsonPath("$.code").value(0));
        return jdbc.sql("SELECT id FROM ord_cart_item WHERE merchant_id=? AND hq_sku_id=?")
                .params(merchant, product).query(String.class).single();
    }

    private String pickup(String selected) {
        return """
                {"storeId":"%d","cartItemIds":["%s"],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00",
                 "memberCouponId":"%d","requestedPoints":10}
                """.formatted(store, selected, date, coupon);
    }

    private JsonNode create(String body, int code) throws Exception {
        return response(send(shop, customer.bearer(), UUID.randomUUID().toString(), body), code);
    }

    private HttpResponse<String> send(String shopCode, String token, String key, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + mall(shopCode, "/orders")))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode response(HttpResponse<String> response, int code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode payload = json.readTree(response.body());
        assertThat(payload.get("code").asInt()).as(response.body()).isEqualTo(code);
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
                VALUES (?, ?, ?, ?, 3, NOW(3), NOW(3))
                """).params(id, merchant, warehouse, id).update();
    }

    private void discounts(int discount) {
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 500, NOW(3), NOW(3), NOW(3))
                """).params(member, merchant, customer.customerId()).update();
        jdbc.sql("""
                INSERT INTO mkt_coupon_template (id, merchant_id, name, type, threshold_amount, discount_amount,
                    store_scope, product_scope, valid_type, valid_days, total_qty, issued_qty, per_customer_limit, status, created_at, updated_at)
                VALUES (?, ?, '抵扣券', 'AMOUNT_OFF', 0, ?, 'ALL', 'ALL', 'RELATIVE', 10, 1, 1, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(coupon, merchant, discount).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2020-01-01', '2099-01-01', NOW(3), NOW(3))
                """).params(coupon, merchant, coupon, customer.customerId(), member).update();
    }
}
