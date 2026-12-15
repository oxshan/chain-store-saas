package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.auth.api.CustomerLoggedInShop;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

@Timeout(40)
class MallCartTest extends CustomerTestSupport {

    private static final AtomicLong MERCHANTS = new AtomicLong(761000L);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long second = store + 1;
    private final long express = store + 10;
    private final long pickup = store + 20;
    private final long both = store + 30;
    private String shop;
    private String cart;
    private String token;

    @AfterEach
    void removeFixtureLoginEvents() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, CustomerLoggedInShop.TOPIC).update();
    }

    @BeforeEach
    void setup() throws Exception {
        shop = createShop(merchant, "ACTIVE");
        cart = mall(shop, "/cart");
        token = login(shop, newPhone()).bearer();
        location(merchant, store, false);
        location(merchant, second, false);
        product(express, 0, 0, "EXPRESS_ONLY", 800);
        product(express + 1, store, express, "EXPRESS_ONLY", 1200);
        product(express + 2, second, express, "EXPRESS_ONLY", 1400);
        product(pickup, 0, 0, "PICKUP_ONLY", 600);
        product(pickup + 1, store, pickup, "PICKUP_ONLY", 700);
        product(both, 0, 0, "BOTH", 500);
        product(both + 1, store, both, "BOTH", 500);
        stock(store, express + 1, 1000);
        stock(second, express + 2, 3);
        stock(store, pickup + 1, 5);
        stock(store, both + 1, 10);
    }

    @Test
    void canonicalOptionsMergeAcrossCopiesAndChangedChoicesBecomeInvalid() throws Exception {
        options(express + 1);
        options(express + 2);
        long candle = (express + 1) * 10;
        long otherCandle = (express + 2) * 10;
        JsonNode first = add(store, express, 1, options(candle, " 生日快乐 ", false));
        JsonNode item = first.at("/validItems/0");
        assertThat(item.get("id").isString()).isTrue();
        assertThat(item.get("hqProductId").asString()).isEqualTo(String.valueOf(express));
        assertThat(item.get("hqSkuId").asString()).isEqualTo(String.valueOf(express));
        assertThat(item.get("options").size()).isEqualTo(2);
        assertThat(item.get("options").toString()).contains("生日快乐", "蜡烛").doesNotContain(" 生日快乐 ");
        assertThat(item.get("price").isNumber()).isTrue();
        assertThat(item.get("invalidReason").isNull()).isTrue();
        JsonNode merged = add(second, express, 2, options(otherCandle, "生日快乐", true));
        assertThat(merged.get("validItems").size()).isOne();
        assertThat(merged.at("/validItems/0/id")).isEqualTo(item.get("id"));
        assertThat(merged.at("/validItems/0/qty").asInt()).isEqualTo(3);
        assertThat(merged.get("selectedAmount").asLong()).isEqualTo(4200);
        JsonNode different = add(store, express, 1, options(candle, "快乐", true));
        assertThat(different.get("validItems").size()).isEqualTo(2);
        assertThat(different.get("selectedAmount").asLong()).isEqualTo(4800);
        jdbc.sql("UPDATE prd_option SET choices = '[\"三根\"]' WHERE id = ?").param(otherCandle).update();
        JsonNode changed = read(second);
        assertThat(changed.get("invalidItems").size()).isEqualTo(2);
        assertThat(changed.at("/invalidItems/0/invalidReason").asString()).isEqualTo("OPTIONS_CHANGED");
        assertThat(changed.get("selectedQty").asInt()).isZero();
        assertThat(read(store).get("validItems").size()).isEqualTo(2);
    }

    @Test
    void emptyOptionsAndRetriesMergeOnlyIndependentAdds() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = addBody(store, express, 2, null);
        var first = mvc.perform(addRequest(body, key)).andExpect(jsonPath("$.code").value(0)).andReturn();
        mvc.perform(addRequest(body, key)).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(result -> assertThat(data(result)).isEqualTo(data(first)));
        add(store, express, 1, "null");
        JsonNode result = add(store, express, 1, "[]");
        assertThat(result.get("validItems").size()).isOne();
        assertThat(result.at("/validItems/0/qty").asInt()).isEqualTo(4);
        assertThat(result.at("/validItems/0/options").size()).isZero();
        assertThat(jdbc.sql("SELECT options_hash FROM ord_cart_item WHERE hq_sku_id = ?")
                .param(express).query(String.class).single()).isEqualTo("d751713988987e9331980363e24189ce");
        String id = result.at("/validItems/0/id").asString();
        write(delete(cart + "/items/" + id).param("storeId", String.valueOf(store)), null, token, 0);
        assertThat(read(store).get("validItems").size()).isZero();
        assertThat(add(store, express, 1, null).at("/validItems/0/id").asString()).isNotEqualTo(id);
    }

    @Test
    void switchingStoresRepricesAndOnlyClearsCurrentInvalidItems() throws Exception {
        add(store, express, 4, null);
        add(store, pickup, 1, null);
        JsonNode switched = read(second);
        assertThat(switched.get("storeId").asString()).isEqualTo(String.valueOf(second));
        assertThat(switched.at("/validItems/0/availableStock").asInt()).isEqualTo(3);
        assertThat(switched.at("/validItems/0/price").asInt()).isEqualTo(1400);
        assertThat(switched.get("selectedAmount").asInt()).isEqualTo(5600);
        assertThat(switched.at("/invalidItems/0/invalidReason").asString()).isEqualTo("NOT_AVAILABLE");
        assertThat(switched.at("/invalidItems/0/title").isNull()).isTrue();
        assertThat(switched.get("fulfillmentConflict").asBoolean()).isFalse();
        assertThat(read(store).get("validItems").size()).isEqualTo(2);
        select(second, false);
        assertThat(read(store).get("selectedAmount").asLong()).isEqualTo(700);
        JsonNode cleared = write(post(cart + "/items/clear-invalid"), storeBody(second), token, 0);
        assertThat(cleared.get("invalidItems").size()).isZero();
        assertThat(read(store).get("validItems").size()).isOne();
        jdbc.sql("UPDATE inv_sku_stock SET available = 0 WHERE sku_id = ?").param(express + 1).update();
        assertThat(reason()).isEqualTo("OUT_OF_STOCK");
        jdbc.sql("UPDATE prd_product SET status = 'OFF_SHELF' WHERE id = ?").param(express + 1).update();
        assertThat(reason()).isEqualTo("OFF_SHELF");
        assertThat(read(second).get("validItems").size()).isOne();
        jdbc.sql("UPDATE prd_product SET status = 'OFF_SHELF' WHERE id = ?").param(express).update();
        assertThat(read(second).at("/invalidItems/0/invalidReason").asString()).isEqualTo("OFF_SHELF");
        write(post(cart + "/items"), addBody(store, express, 1, null), token, 162001);
    }

    @Test
    void selectionCountsOnlyValidRowsAndGroupsEachFulfillmentTypeOnce() throws Exception {
        String id = add(store, express, 2, null).at("/validItems/0/id").asString();
        assertThat(add(store, both, 2, null).get("groups").size()).isZero();
        JsonNode all = add(store, pickup, 1, null);
        assertThat(all.get("fulfillmentConflict").asBoolean()).isTrue();
        assertThat(all.get("allSelected").asBoolean()).isTrue();
        assertThat(all.get("selectedQty").asInt()).isEqualTo(5);
        assertThat(all.get("selectedAmount").asLong()).isEqualTo(4100);
        assertThat(all.get("groups").size()).isEqualTo(3);
        assertThat(all.at("/groups/0/fulfillmentType").asString()).isEqualTo("EXPRESS_ONLY");
        assertThat(all.at("/groups/0/itemIds/0").isString()).isTrue();
        assertThat(all.at("/groups/0/itemIds/0").asString()).isEqualTo(id);
        assertThat(all.at("/groups/0/selectedAmount").asLong()).isEqualTo(2400);
        assertThat(all.at("/groups/1/fulfillmentType").asString()).isEqualTo("PICKUP_ONLY");
        assertThat(all.at("/groups/2/fulfillmentType").asString()).isEqualTo("BOTH");
        JsonNode deselected = change(id, "\"selected\":false", 0);
        assertThat(deselected.get("groups").size()).isZero();
        assertThat(deselected.get("allSelected").asBoolean()).isFalse();
        assertThat(deselected.get("selectedQty").asInt()).isEqualTo(3);
        assertThat(change(id, "\"qty\":3", 0).get("selectedQty").asInt()).isEqualTo(3);
        assertThat(select(store, true).get("selectedAmount").asLong()).isEqualTo(5300);
        assertThat(select(store, false).get("selectedQty").asInt()).isZero();
        assertThat(add(store, express, 1, null).get("selectedQty").asInt()).isEqualTo(4);
    }

    @Test
    void sharedStockUsesHqSkuAndWarehouseRegardlessOfPickupStore() throws Exception {
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = 'SHARED' WHERE id = ?").param(merchant).update();
        location(merchant, store + 2, true);
        stock(store + 2, express, 8);
        JsonNode item = add(store, express, 1, null).at("/validItems/0");
        assertThat(item.get("price").asInt()).isEqualTo(800);
        assertThat(item.get("availableStock").asInt()).isEqualTo(8);
        assertThat(read(second).at("/validItems/0")).isEqualTo(item);
    }

    @Test
    void otherCustomerAndOtherMerchantCannotReadChangeOrDeleteTheRow() throws Exception {
        String id = add(store, express, 1, null).at("/validItems/0/id").asString();
        long other = MERCHANTS.incrementAndGet();
        String otherCart = mall(createShop(other, "ACTIVE"), "/cart");
        location(other, other * 100, false);
        assertIsolated(otherCart, other * 100, token, id);
        assertIsolated(cart, store, login(shop, newPhone()).bearer(), id);
        mvc.perform(get(cart).param("storeId", String.valueOf(other * 100)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(133001));
        write(post(otherCart + "/items"), addBody(other * 100, express, 1, null), token, 162001);
        JsonNode own = read(store);
        assertThat(own.at("/validItems/0/id").asString()).isEqualTo(id);
        assertThat(own.get("selectedQty").asInt()).isOne();
    }

    private void assertIsolated(String path, long location, String bearer, String id) throws Exception {
        mvc.perform(get(path).header("Authorization", bearer).param("storeId", String.valueOf(location)))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.validItems").isEmpty())
                .andExpect(jsonPath("$.data.invalidItems").isEmpty());
        String selection = "{\"storeId\":\"" + location + "\",\"selected\":false}";
        write(put(path + "/items/" + id), selection, bearer, 163002);
        write(delete(path + "/items/" + id).param("storeId", String.valueOf(location)), null, bearer, 163002);
        write(patch(path + "/selection"), selection, bearer, 0);
        write(post(path + "/items/clear-invalid"), storeBody(location), bearer, 0);
    }

    @Test
    void requiresCustomerAndIdempotencyKey() throws Exception {
        mvc.perform(get(cart).param("storeId", String.valueOf(store)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
        mvc.perform(get(cart).param("storeId", String.valueOf(store)).header("Authorization", merchantToken(merchant)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
        String body = addBody(store, express, 1, null);
        mvc.perform(post(cart + "/items").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
        mvc.perform(post(cart + "/items").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100003));
        mvc.perform(addRequest(body, "invalid!key")).andExpect(jsonPath("$.code").value(100004));
        mvc.perform(addRequest(body, "short")).andExpect(jsonPath("$.code").value(100004));
        assertThat(read(store).get("allSelected").asBoolean()).isFalse();
    }

    @Test
    void fractionalQuantitiesAreRejectedInsteadOfTruncated() throws Exception {
        String id = add(store, express, 2, null).at("/validItems/0/id").asString();
        change(id, "\"qty\":1.5", 100002);
        write(post(cart + "/items"), addBody(store, express, 1, null).replace("\"qty\":1", "\"qty\":1.5"), token, 100002);
        assertThat(read(store).get("selectedQty").asInt()).isEqualTo(2);
    }

    @Test
    void retriesAreScopedByCustomerAndBusinessErrorsAreReplayed() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = addBody(second, express, 4, null);
        mvc.perform(addRequest(body, key)).andExpect(jsonPath("$.code").value(162002));
        jdbc.sql("UPDATE inv_sku_stock SET available = 8 WHERE sku_id = ?").param(express + 2).update();
        mvc.perform(addRequest(body, key)).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.code").value(162002));
        String other = login(shop, newPhone()).bearer();
        mvc.perform(post(cart + "/items").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", other).header("Idempotency-Key", key))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.selectedQty").value(4));
        assertThat(read(store).get("selectedQty").asInt()).isZero();
    }

    @Test
    void validatesBoundariesAndRollsBackExcessQuantity() throws Exception {
        write(post(cart + "/items"), "{}", token, 100001);
        write(post(cart + "/items"), addBody(store, express, 0, null), token, 100001);
        write(post(cart + "/items"), addBody(store, express, 1000, null), token, 100001);
        write(post(cart + "/items"), addBody(store, express, 1, "[null]"), token, 100001);
        write(post(cart + "/items"), addBody(store, express, 1, options(90, "未知", false)), token, 100001);
        write(patch(cart + "/selection"), storeBody(store), token, 100001);
        write(post(cart + "/items/clear-invalid"), "{\"storeId\":\"0\"}", token, 100001);
        write(post(cart + "/items"), addBody(second, express, 4, null), token, 162002);
        assertThat(read(store).get("validItems").size()).isZero();
        String id = add(store, express, 999, null).at("/validItems/0/id").asString();
        write(post(cart + "/items"), addBody(store, express, 1, null), token, 160001);
        write(put(cart + "/items/" + id), storeBody(store), token, 100001);
        change(id, "\"qty\":-1", 100001);
        write(put(cart + "/items/" + id), "{\"storeId\":\"" + second + "\",\"qty\":4,\"selected\":false}", token, 162002);
        assertThat(read(store).get("selectedQty").asInt()).isEqualTo(999);
    }

    @Test
    void concurrentDistinctKeysAccumulateAndSameKeyExecutesOnce() throws Exception {
        List<Integer> distinct = race(false);
        assertThat(distinct).containsOnly(0);
        assertThat(read(store).get("selectedQty").asInt()).isEqualTo(distinct.size());
        List<Integer> duplicate = race(true);
        assertThat(duplicate).contains(0).containsOnly(0, 103002);
        JsonNode result = read(store);
        assertThat(result.get("validItems").size()).isOne();
        assertThat(result.get("selectedQty").asInt()).isEqualTo(distinct.size() + 1);
    }

    @Test
    void concurrentIncrementsCannotExceedStockAndFailedAddsDoNotReselect() throws Exception {
        jdbc.sql("UPDATE inv_sku_stock SET available = 2 WHERE sku_id = ?").param(express + 1).update();
        assertThat(race(false)).containsExactlyInAnyOrder(0, 0, 162002, 162002, 162002, 162002);
        assertThat(read(store).get("selectedQty").asInt()).isEqualTo(2);
        select(store, false);
        write(post(cart + "/items"), addBody(store, express, 1, null), token, 162002);
        JsonNode item = read(store).at("/validItems/0");
        assertThat(item.get("qty").asInt()).isEqualTo(2);
        assertThat(item.get("selected").asBoolean()).isFalse();
    }

    private List<Integer> race(boolean sameKey) throws Exception {
        int workers = 6;
        var pool = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        String common = UUID.randomUUID().toString();
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < workers; index++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                    String key = sameKey ? common : UUID.randomUUID().toString();
                    var result = mvc.perform(addRequest(addBody(store, express, 1, null), key))
                            .andExpect(status().isOk()).andReturn();
                    return json.readTree(result.getResponse().getContentAsString()).get("code").asInt();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> future : futures) {
                codes.add(future.get(10, TimeUnit.SECONDS));
            }
            return codes;
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private JsonNode read(long location) throws Exception {
        return data(mvc.perform(get(cart).param("storeId", String.valueOf(location)).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn());
    }

    private String reason() throws Exception {
        return read(store).at("/invalidItems/0/invalidReason").asString();
    }

    private JsonNode add(long location, long sku, int qty, String choices) throws Exception {
        return write(post(cart + "/items"), addBody(location, sku, qty, choices), token, 0);
    }

    private String addBody(long location, long sku, int qty, String choices) {
        return "{\"storeId\":\"" + location + "\",\"hqSkuId\":\"" + sku + "\",\"qty\":" + qty
                + (choices == null ? "" : ",\"options\":" + choices) + "}";
    }

    private String storeBody(long location) {
        return "{\"storeId\":\"" + location + "\"}";
    }

    private String options(long id, String text, boolean reverse) {
        String candle = "{\"optionId\":\"" + id + "\",\"value\":\"一根\"}";
        String card = "{\"optionId\":\"" + (id + 1) + "\",\"value\":\"" + text + "\"}";
        return "[" + (reverse ? card + "," + candle : candle + "," + card) + "]";
    }

    private MockHttpServletRequestBuilder addRequest(String body, String key) {
        return post(cart + "/items").header("Authorization", token).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode select(long location, boolean selected) throws Exception {
        return write(patch(cart + "/selection"),
                "{\"storeId\":\"" + location + "\",\"selected\":" + selected + "}", token, 0);
    }

    private JsonNode change(String id, String fields, int code) throws Exception {
        return write(put(cart + "/items/" + id), "{\"storeId\":\"" + store + "\"," + fields + "}", token, code);
    }

    private JsonNode write(MockHttpServletRequestBuilder request, String body, String bearer, int code) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return data(mvc.perform(request.header("Authorization", bearer).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(code)).andReturn());
    }

    private void location(long owner, long id, boolean warehouse) {
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, '门店', ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, owner, warehouse ? "WAREHOUSE" : "STORE", warehouse, "store" + id).update();
    }

    private void product(long id, long location, long source, String fulfillment, int price) {
        String owner = source == 0 ? "HQ" : "BRANCH";
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id,
                    title, image_keys, detail_html, fulfillment_type, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 1, '蛋糕', '[]', '', ?, 'ON_SALE', NOW(3), NOW(3))
                """).params(id, merchant, owner, location, source, fulfillment).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                    spec_json, spec_text, price, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, '{}', '6寸', ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchant, id, owner, location, source, price).update();
    }

    private void stock(long location, long sku, int available) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(sku, merchant, location, sku, available).update();
    }

    private void options(long product) {
        jdbc.sql("""
                INSERT INTO prd_option (id, merchant_id, product_id, name, type, required, choices, created_at, updated_at)
                VALUES (?, ?, ?, '蜡烛', 'SELECT', 1, '["一根","两根"]', NOW(3), NOW(3)),
                       (?, ?, ?, '贺卡', 'TEXT', 0, '[]', NOW(3), NOW(3))
                """).params(product * 10, merchant, product, product * 10 + 1, merchant, product).update();
    }
}
