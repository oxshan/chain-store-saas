package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.auth.api.CustomerLoggedInShop;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

@Timeout(40)
class MallOrderPreviewTest extends CustomerTestSupport {

    private static final AtomicLong MERCHANTS = new AtomicLong(762000L);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long both = store + 10;
    private final long pickup = store + 20;
    private final long express = store + 30;
    private final long member = store + 40;
    private final long coupon = store + 50;
    private String shop;
    private Session customer;

    @BeforeEach
    void setup() throws Exception {
        shop = openShop(merchant);
        customer = login(shop, newPhone());
        product(both, "BOTH", 101, 60);
        product(pickup, "PICKUP_ONLY", 80, 0);
        product(express, "EXPRESS_ONLY", 120, 0);
        jdbc.sql("""
                INSERT INTO prd_option (id, merchant_id, product_id, name, type, required, choices, created_at, updated_at)
                VALUES (?, ?, ?, '贺卡', 'TEXT', 0, '[]', NOW(3), NOW(3))
                """).params(both, merchant, both + 1).update();
        jdbc.sql("""
                INSERT INTO ful_freight_template (id, merchant_id, name, charge_type, created_at, updated_at)
                VALUES (?, ?, '普通快递', 'BY_PIECE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        jdbc.sql("""
                INSERT INTO ful_freight_rule (id, merchant_id, template_id, region_codes, is_default,
                    first_unit, first_fee, additional_unit, additional_fee, created_at, updated_at)
                VALUES (?, ?, ?, '[]', 1, 1, 100, 1, 10, NOW(3), NOW(3))
                """).params(store, merchant, store).update();
    }

    @AfterEach
    void removeFixtureLoginEvents() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, CustomerLoggedInShop.TOPIC).update();
    }

    @Test
    void mallDocsExposeReadOnlyPreviewAndStringIds() throws Exception {
        JsonNode docs = json.readTree(mvc.perform(get("/v3/api-docs/mall")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode operation = docs.get("paths").get("/api/mall/v1/{shopCode}/orders/preview").get("post");
        assertThat(operation.get("parameters").toString()).doesNotContain("Idempotency-Key");
        JsonNode schemas = docs.at("/components/schemas");
        assertThat(schemas.at("/OrderPreviewCouponRspDTO/properties/memberCouponId/type").asString()).isEqualTo("string");
        assertThat(schemas.at("/OrderPreviewReqDTO/properties/storeId/type").asString()).isEqualTo("string");
        assertThat(schemas.at("/OrderPreviewRspDTO/properties").propertyNames()).contains("availableCoupons",
                "unavailableCoupons", "fulfillmentConflict", "storeId", "fulfillmentType", "totals", "groups");
    }

    @Test
    void expressQuoteUsesStorePricesAndConservesEveryAmountWithoutReservingResources() throws Exception {
        seedMemberAndCoupons();
        jdbc.sql("""
                INSERT INTO mkt_full_reduction (id, merchant_id, name, tiers, store_scope, product_scope,
                    start_at, end_at, status, created_at, updated_at)
                VALUES (?, ?, '满减', '[{"threshold":300,"reduce":10}]', 'ALL', 'ALL',
                    '2020-01-01', '2099-01-01', 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        String first = add(both, 1, "甲");
        String second = add(both, 2, "乙");
        String body = request(store, "EXPRESS", cart(first, second) + ",\"provinceCode\":\"330000\","
                + "\"memberCouponId\":\"" + coupon + "\",\"requestedPoints\":10");
        LocalDateTime start = LocalDateTime.now(clock);
        JsonNode result = preview(body, 0);
        assertThat(preview(body, 0).get("totals")).isEqualTo(result.get("totals"));
        assertThat(result.get("storeId").isString()).isTrue();
        assertThat(result.get("storeId").asString()).isEqualTo(String.valueOf(store));
        assertThat(result.get("fulfillmentType").asString()).isEqualTo("EXPRESS");
        assertThat(result.get("fulfillmentConflict").asBoolean()).isFalse();
        assertThat(result.get("groups").size()).isZero();
        assertThat(result.get("memberCouponId").asString()).isEqualTo(String.valueOf(coupon));
        assertThat(result.get("usablePoints").asInt()).isEqualTo(136);
        assertThat(result.get("maxPointsAmount").isNumber()).isTrue();
        assertThat(result.get("maxPointsAmount").asInt()).isEqualTo(136);
        assertThat(result.get("earliestPickupTime").isNull()).isTrue();
        assertThat(result.get("expectedShipDate").asString()).isIn(start.plusHours(1).toLocalDate().toString(),
                LocalDateTime.now(clock).plusHours(1).toLocalDate().toString());
        assertThat(result.get("availableCoupons").size()).isOne();
        JsonNode available = result.at("/availableCoupons/0");
        assertThat(available.get("memberCouponId").isString()).isTrue();
        assertThat(available.get("templateId").isString()).isTrue();
        assertThat(available.get("type").asString()).isEqualTo("AMOUNT_OFF");
        assertThat(available.get("estimatedDiscountAmount").isNumber()).isTrue();
        assertThat(available.get("estimatedDiscountAmount").asInt()).isEqualTo(20);
        assertThat(available.get("usable").asBoolean()).isTrue();
        assertThat(available.get("validEnd").asString()).endsWith("+08:00");
        assertThat(available.get("unusableReason").isNull()).isTrue();
        assertThat(result.get("unavailableCoupons").size()).isOne();
        assertThat(result.at("/unavailableCoupons/0/unusableReason").asString()).isEqualTo("未达到使用门槛");
        assertThat(result.at("/unavailableCoupons/0/usable").asBoolean()).isFalse();
        assertThat(result.at("/items/0/cartItemId").asString()).isEqualTo(first);
        assertThat(result.at("/items/1/cartItemId").asString()).isEqualTo(second);
        assertThat(result.at("/items/1/itemIndex").asInt()).isOne();
        assertThat(result.at("/items/1/options/0/value").asString()).isEqualTo("乙");
        assertThat(result.at("/items/0/hqSkuId").isString()).isTrue();
        assertThat(result.at("/items/0/price").isNumber()).isTrue();
        assertAmounts(result.at("/items/0/amounts"), 101, 3, 6, 3, 0, 89);
        assertAmounts(result.at("/items/1/amounts"), 202, 7, 14, 7, 0, 174);
        assertAmounts(result.get("totals"), 303, 10, 20, 10, 120, 383);
        assertThat(count("ord_cart_item")).isEqualTo(2);
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?").param(member).query(Integer.class).single())
                .isEqualTo(500);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?").param(coupon).query(String.class).single())
                .isEqualTo("UNUSED");
        assertUntouched();
    }

    @Test
    void groupsMixedCartAndDirectItemsInRequestOrderAndAllowsSubsetRetry() throws Exception {
        String first = add(pickup, 1, null);
        String second = add(both, 2, "贺卡");
        String third = add(express, 1, null);
        JsonNode conflict = preview(request(store, "PICKUP", cart(first, second, third)), 0);
        assertConflict(conflict);
        assertThat(conflict.at("/groups/0/itemIds/0").isString()).isTrue();
        assertThat(conflict.at("/groups/0/itemIds/0").asString()).isEqualTo(third);
        assertThat(conflict.at("/groups/1/itemIds/0").asString()).isEqualTo(first);
        assertThat(conflict.at("/groups/2/itemIds/0").asString()).isEqualTo(second);
        String rows = direct(item(pickup, 1, null), item(both, 2, "贺卡"), item(express, 1, null));
        JsonNode direct = preview(request(store, "PICKUP", rows), 0);
        assertConflict(direct);
        for (JsonNode group : direct.get("groups")) {
            assertThat(group.get("itemIds").size()).isZero();
        }
        assertThat(direct.at("/items/0/cartItemId").isNull()).isTrue();

        LocalDateTime earliest = LocalDateTime.now(clock).plusHours(1).truncatedTo(ChronoUnit.SECONDS);
        JsonNode retry = preview(request(store, "PICKUP", cart(first, second) + ",\"requestedPoints\":2147483647"), 0);
        assertThat(retry.get("fulfillmentConflict").asBoolean()).isFalse();
        assertThat(retry.get("earliestPickupTime").asString()).endsWith("+08:00");
        assertThat(OffsetDateTime.parse(retry.get("earliestPickupTime").asString()).toLocalDateTime())
                .isBetween(earliest, LocalDateTime.now(clock).plusHours(1));
        assertThat(retry.get("expectedShipDate").isNull()).isTrue();
        assertAmounts(retry.get("totals"), 282, 0, 0, 0, 0, 282);
        assertThat(count("mbr_member")).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_cart_item WHERE merchant_id = ? AND selected = 1")
                .param(merchant).query(Integer.class).single()).isEqualTo(3);
        assertUntouched();
    }

    @Test
    void aggregatesActualStockForDifferentOptionsAndRejectsStaleOptions() throws Exception {
        String first = add(both, 2, "甲");
        String second = add(both, 2, "乙");
        preview(request(store, "PICKUP", cart(first, second)), 162002);
        preview(request(store, "PICKUP", direct(item(both, 2, "甲"), item(both, 2, "乙"))), 162002);
        jdbc.sql("UPDATE prd_option SET name = '祝福' WHERE id = ?").param(both).update();
        preview(request(store, "PICKUP", cart(first)), 162001);
        assertThat(count("ord_cart_item")).isEqualTo(2);
        assertUntouched();
    }

    @Test
    void authenticatesAndScopesCartCouponsMembersAndStoresToCurrentCustomerAndMerchant() throws Exception {
        seedMemberAndCoupons();
        String own = add(both, 1, null);
        String cartBody = request(store, "PICKUP", cart(own));
        String rows = direct(item(both, 1, null));
        String selected = rows + ",\"memberCouponId\":\"" + coupon + "\"";
        mvc.perform(post(mall(shop, "/orders/preview")).contentType(MediaType.APPLICATION_JSON).content(cartBody))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(mall(shop, "/orders/preview")).contentType(MediaType.APPLICATION_JSON).content(cartBody)
                .header("Authorization", merchantToken(merchant))).andExpect(status().isUnauthorized());
        Session stranger = login(shop, newPhone());
        preview(shop, stranger, cartBody, 163002);
        preview(shop, stranger, request(store, "PICKUP", selected), 162007);
        JsonNode foreign = preview(shop, stranger, request(store, "PICKUP", rows
                + ",\"memberId\":\"" + member + "\",\"customerId\":\"" + customer.customerId() + "\""), 0);
        assertThat(foreign.get("usablePoints").asInt()).isZero();
        assertThat(foreign.get("availableCoupons").size()).isZero();
        assertThat(foreign.get("unavailableCoupons").size()).isZero();
        long other = MERCHANTS.incrementAndGet();
        String otherShop = openShop(other);
        long otherStore = other * 100;
        preview(otherShop, customer, request(otherStore, "PICKUP", cart(own)), 163002);
        preview(otherShop, customer, request(otherStore, "PICKUP", rows), 162001);
        preview(request(otherStore, "PICKUP", rows), 133001);
        location(merchant, store + 1, false);
        preview(request(store + 1, "PICKUP", cart(own)), 162001);
        jdbc.sql("UPDATE ord_cart_item SET selected = 0 WHERE id = ?").param(own).update();
        preview(cartBody, 163002);
        assertThat(count("mbr_member")).isOne();
        assertUntouched();
    }

    @Test
    void sharedStockUsesWarehouseQuantityAndHqPriceButPickupUsesTheSelectedStore() throws Exception {
        long warehouse = store + 2;
        location(merchant, warehouse, true);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = 'SHARED' WHERE id = ?").param(merchant).update();
        stock(warehouse, both, 1);
        preview(request(store, "PICKUP", direct(item(both, 2, null))), 162002);
        JsonNode result = preview(request(store, "PICKUP", direct(item(both, 1, null))), 0);
        assertAmounts(result.get("totals"), 111, 0, 0, 0, 0, 111);
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE sku_id = ?")
                .param(both).query(Integer.class).single()).isOne();
        preview(request(warehouse, "PICKUP", direct(item(both, 1, null))), 133001);
        assertUntouched();
    }

    @Test
    void sameCustomerCannotUseAnotherMerchantsCouponsOrPoints() throws Exception {
        seedMemberAndCoupons();
        long other = MERCHANTS.incrementAndGet();
        openShop(other);
        jdbc.sql("UPDATE mbr_member SET merchant_id = ? WHERE id = ?").params(other, member).update();
        jdbc.sql("UPDATE mkt_member_coupon SET merchant_id = ? WHERE merchant_id = ?").params(other, merchant).update();
        jdbc.sql("UPDATE mkt_coupon_template SET merchant_id = ? WHERE merchant_id = ?").params(other, merchant).update();
        String rows = direct(item(both, 1, null)) + ",\"requestedPoints\":2147483647";
        preview(request(store, "PICKUP", rows + ",\"memberCouponId\":\"" + coupon + "\""), 162007);
        JsonNode result = preview(request(store, "PICKUP", rows), 0);
        assertThat(result.get("usablePoints").asInt()).isZero();
        assertThat(result.get("availableCoupons").size()).isZero();
        assertThat(result.get("unavailableCoupons").size()).isZero();
        assertThat(count("mbr_member")).isZero();
        assertUntouched();
    }

    @Test
    void rejectsInvalidSourcesQuantitiesOptionsAndUnavailableMerchandise() throws Exception {
        String row = item(both, 1, null);
        for (String fields : List.of("\"items\":[]", "\"items\":[null]", "\"cartItemIds\":[]", cart("2", "2"),
                cart("3") + "," + direct(row), direct(item(both, 0, null)), direct(item(both, 1000, null)),
                direct(item(pickup, 1, "异商品选项")), direct(row) + ",\"requestedPoints\":-1")) {
            preview(request(store, "PICKUP", fields), 100001);
        }
        preview("{\"storeId\":\"" + store + "\",\"fulfillmentType\":\"PICKUP\"}", 100001);
        preview(request(store, "PICKUP", direct(row.replace("\"qty\":1", "\"qty\":1.5"))), 100002);
        preview(request(store, "PICKUP", direct(row) + ",\"requestedPoints\":0.5"), 100002);
        preview(request(store, "EXPRESS", direct(row)), 100001);
        preview(request(store, "PICKUP", direct(item(express, 1, null))), 162003);
        preview(request(store, "PICKUP", direct(item(both + 1, 1, null))), 162001);
        jdbc.sql("UPDATE prd_option SET required = 1 WHERE id = ?").param(both).update();
        preview(request(store, "PICKUP", direct(row)), 100001);
        jdbc.sql("UPDATE prd_product SET status = 'OFF_SHELF' WHERE id = ?").param(both).update();
        preview(request(store, "PICKUP", direct(row)), 162001);
        assertUntouched();
    }

    @Test
    void validatesStoreMerchantAndShippingRulesAndDoesNotQuotePartialFreight() throws Exception {
        String rows = direct(item(both, 1, null));
        String pickupBody = request(store, "PICKUP", rows);
        String shipping = request(store, "EXPRESS", rows + ",\"provinceCode\":\"330000\"");
        assertThat(preview(request(store, "EXPRESS", direct(item(express, 1, null))
                + ",\"provinceCode\":\"330000\""), 0).get("expectedShipDate").isNull()).isTrue();
        preview(shipping.replace("330000", "999999"), 170006);
        jdbc.sql("UPDATE ful_freight_rule SET deliverable = 0 WHERE id = ?").param(store).update();
        preview(shipping, 162012);
        jdbc.sql("UPDATE ful_freight_template SET merchant_id = ? WHERE id = ?").params(merchant + 10000, store).update();
        preview(shipping, 173001);
        jdbc.sql("UPDATE plat_merchant SET express_enabled = 0 WHERE id = ?").param(merchant).update();
        preview(shipping, 162005);
        jdbc.sql("UPDATE store_location SET pickup_enabled = 0 WHERE id = ?").param(store).update();
        preview(pickupBody, 162004);
        jdbc.sql("UPDATE store_location SET status = 'DISABLED' WHERE id = ?").param(store).update();
        preview(pickupBody, 133002);
        jdbc.sql("UPDATE plat_merchant SET status = 'SUSPENDED' WHERE id = ?").param(merchant).update();
        preview(pickupBody, 111001);
        preview("missing" + merchant, customer, pickupBody, 113001);
        assertUntouched();
    }

    @Test
    void couponCanCoverAllGoodsAndPointsRemainOptionalAndCapped() throws Exception {
        seedMemberAndCoupons();
        String items = direct(item(both, 1, null));
        JsonNode noPoints = preview(request(store, "PICKUP", items), 0);
        assertThat(noPoints.get("usablePoints").asInt()).isEqualTo(50);
        assertAmounts(noPoints.get("totals"), 101, 0, 0, 0, 0, 101);
        String maximum = items + ",\"requestedPoints\":2147483647";
        assertAmounts(preview(request(store, "PICKUP", maximum), 0).get("totals"), 101, 0, 0, 50, 0, 51);
        preview(request(store, "PICKUP", items + ",\"memberCouponId\":\"" + (coupon + 1) + "\""), 162007);
        jdbc.sql("UPDATE mkt_coupon_template SET discount_amount = 101 WHERE id = ?").param(coupon).update();
        JsonNode zero = preview(request(store, "PICKUP", maximum + ",\"memberCouponId\":\"" + coupon + "\""), 0);
        assertAmounts(zero.get("totals"), 101, 0, 101, 0, 0, 0);
        assertThat(zero.get("usablePoints").asInt()).isZero();
        assertThat(count("ord_cart_item")).isZero();
        assertUntouched();
    }

    private void assertAmounts(JsonNode amounts, int goods, int reduction, int discount, int points, int freight, int pay) {
        assertThat(amounts).isEqualTo(json.readTree("""
                {"goodsAmount":%d,"fullReductionAmount":%d,"couponAmount":%d,"promotionAmount":%d,
                 "pointsUsed":%d,"pointsAmount":%d,"freightAmount":%d,"payAmount":%d}
                """.formatted(goods, reduction, discount, reduction + discount, points, points, freight, pay)));
    }

    private void assertConflict(JsonNode result) {
        assertThat(result.get("storeId").asString()).isEqualTo(String.valueOf(store));
        assertThat(result.get("fulfillmentType").asString()).isEqualTo("PICKUP");
        assertThat(result.get("fulfillmentConflict").asBoolean()).isTrue();
        assertThat(result.get("items").size()).isEqualTo(3);
        assertThat(result.get("groups").size()).isEqualTo(3);
        assertThat(result.at("/groups/0/fulfillmentType").asString()).isEqualTo("EXPRESS_ONLY");
        assertThat(result.at("/groups/0/itemIndexes").toString()).isEqualTo("[2]");
        assertThat(result.at("/groups/1/fulfillmentType").asString()).isEqualTo("PICKUP_ONLY");
        assertThat(result.at("/groups/1/itemIndexes").toString()).isEqualTo("[0]");
        assertThat(result.at("/groups/2/fulfillmentType").asString()).isEqualTo("BOTH");
        assertThat(result.at("/groups/2/itemIndexes").toString()).isEqualTo("[1]");
        assertThat(result.at("/groups/2/selectedQty").asInt()).isEqualTo(2);
        assertThat(result.at("/groups/2/selectedAmount").isNumber()).isTrue();
        assertThat(result.at("/groups/2/selectedAmount").asInt()).isEqualTo(202);
        for (JsonNode row : result.get("items")) {
            assertThat(row.get("amounts").isNull()).isTrue();
        }
        for (String field : List.of("totals", "memberCouponId", "earliestPickupTime", "expectedShipDate")) {
            assertThat(result.get(field).isNull()).isTrue();
        }
        assertThat(result.get("availableCoupons").toString()).isEqualTo("[]");
        assertThat(result.get("unavailableCoupons").toString()).isEqualTo("[]");
        assertThat(result.get("usablePoints").asInt()).isZero();
        assertThat(result.get("maxPointsAmount").asInt()).isZero();
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE merchant_id = ?").param(merchant).query(Integer.class).single();
    }

    private void assertUntouched() {
        for (String table : List.of("plat_merchant_setting", "inv_stock_ledger", "mbr_points_ledger", "ord_item_snapshot",
                "store_pickup_slot_booking", "store_pickup_slot_reservation")) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE sku_id = ?")
                .param(both + 1).query(Integer.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic <> ?")
                .params(merchant, CustomerLoggedInShop.TOPIC).query(Integer.class).single()).isZero();
    }

    private JsonNode preview(String body, int code) throws Exception {
        return preview(shop, customer, body, code);
    }

    private JsonNode preview(String shopCode, Session session, String body, int code) throws Exception {
        return data(mvc.perform(post(mall(shopCode, "/orders/preview")).header("Authorization", session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(code)).andReturn());
    }

    private String request(long location, String type, String fields) {
        return "{\"storeId\":\"" + location + "\",\"fulfillmentType\":\"" + type + "\"," + fields + "}";
    }

    private String cart(String... ids) {
        return "\"cartItemIds\":" + json.writeValueAsString(ids);
    }

    private String direct(String... rows) {
        return "\"items\":[" + String.join(",", rows) + "]";
    }

    private String item(long sku, int qty, String text) {
        String choices = text == null ? "" : ",\"options\":[{\"optionId\":\"" + both + "\",\"value\":\"" + text + "\"}]";
        return "{\"hqSkuId\":\"" + sku + "\",\"qty\":" + qty + choices + "}";
    }

    private String add(long sku, int qty, String text) throws Exception {
        String body = "{\"storeId\":\"" + store + "\"," + item(sku, qty, text).substring(1);
        return data(mvc.perform(post(mall(shop, "/cart/items")).header("Authorization", customer.bearer())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(0)).andReturn()).at("/validItems/0/id").asString();
    }

    private String openShop(long owner) {
        String code = createShop(owner, "ACTIVE");
        jdbc.sql("UPDATE plat_merchant SET express_enabled = 1, pickup_enabled = 1 WHERE id = ?").param(owner).update();
        location(owner, owner * 100, false);
        return code;
    }

    private void location(long owner, long id, boolean warehouse) {
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, '门店', ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, owner, warehouse ? "WAREHOUSE" : "STORE", warehouse, "store" + id, !warehouse).update();
    }

    private void product(long sku, String type, int price, int lead) {
        for (boolean headquarters : List.of(true, false)) {
            long id = headquarters ? sku : sku + 1;
            String owner = headquarters ? "HQ" : "BRANCH";
            long location = headquarters ? 0 : store;
            long source = headquarters ? 0 : sku;
            jdbc.sql("""
                    INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id, title,
                        image_keys, detail_html, fulfillment_type, presale_lead_minutes, freight_template_id, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 1, '蛋糕', '[]', '', ?, ?, ?, 'ON_SALE', NOW(3), NOW(3))
                    """).params(id, merchant, owner, location, source, type, lead, store).update();
            jdbc.sql("""
                    INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                        spec_json, spec_text, price, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, '{"尺寸":"6寸"}', '6寸', ?, 'ACTIVE', NOW(3), NOW(3))
                    """).params(id, merchant, id, owner, location, source, headquarters ? price + 10 : price).update();
        }
        stock(store, sku + 1, 3);
    }

    private void stock(long location, long sku, int available) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(sku, merchant, location, sku, available).update();
    }

    private void seedMemberAndCoupons() {
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 500, NOW(3), NOW(3), NOW(3))
                """).params(member, merchant, customer.customerId()).update();
        for (long id : List.of(coupon, coupon + 1)) {
            jdbc.sql("""
                    INSERT INTO mkt_coupon_template (id, merchant_id, name, type, threshold_amount, discount_amount,
                        store_scope, product_scope, valid_type, valid_days, total_qty, issued_qty, per_customer_limit, status, created_at, updated_at)
                    VALUES (?, ?, '抵扣券', 'AMOUNT_OFF', ?, 20, 'ALL', 'ALL', 'RELATIVE', 10, 1, 1, 1, 'ACTIVE', NOW(3), NOW(3))
                    """).params(id, merchant, id == coupon ? 0 : 300).update();
            jdbc.sql("""
                    INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                        valid_start, valid_end, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'UNUSED', '2020-01-01', '2099-01-01', NOW(3), NOW(3))
                    """).params(id, merchant, id, customer.customerId(), member).update();
        }
    }
}
