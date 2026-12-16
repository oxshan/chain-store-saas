package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.service.OrderCheckoutService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

@Timeout(40)
class OrderPromotionSnapshotIntegrationTest extends CustomerTestSupport {

    private static final long MERCHANT = 765011;
    private static final long CUSTOMER = 76501101;
    private static final long STORE = 76501102;
    private static final long OTHER_STORE = 76501103;
    private static final long WAREHOUSE = 76501104;
    private static final long SKU = 76501105;

    @Autowired
    private OrderCheckoutService checkout;

    @Test
    void onlyTheMatchingStoresActivityReachesTheSnapshotAndPreviewStaysReadOnly() throws Exception {
        String shop = createShop(MERCHANT, "ACTIVE");
        seedSharedProduct();
        jdbc.sql("""
                INSERT INTO mkt_full_reduction (id, merchant_id, name, tiers, store_scope, product_scope,
                    start_at, end_at, status, created_at, updated_at) VALUES
                (76501106, ?, '其他商户', '[{"threshold":50,"reduce":45}]', 'ALL', 'ALL',
                    '2020-01-01', '2099-01-01', 'ACTIVE', NOW(3), NOW(3)),
                (76501107, ?, '指定门店', '[{"threshold":50,"reduce":12}]', 'SPECIFIED', 'ALL',
                    '2020-01-01', '2099-01-01', 'ACTIVE', NOW(3), NOW(3))
                """).params(MERCHANT + 1, MERCHANT).update();
        jdbc.sql("""
                INSERT INTO mkt_full_reduction_scope_relation
                    (id, merchant_id, activity_id, scope_type, target_id, created_at, updated_at)
                VALUES (76501108, ?, 76501107, 'STORE', ?, NOW(3), NOW(3))
                """).params(MERCHANT, STORE).update();

        assertThat(snapshot(STORE)).isEqualTo(json.readTree("""
                {"fullReductions":[{"activityId":"76501107","discountAmount":12}],
                 "fullReductionAmount":12,"memberCouponId":null,"couponAmount":0}
                """));
        assertThat(snapshot(OTHER_STORE)).isEqualTo(json.readTree("""
                {"fullReductions":[],"fullReductionAmount":0,"memberCouponId":null,"couponAmount":0}
                """));
        JsonNode result = data(mvc.perform(post(mall(shop, "/orders/preview"))
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(CUSTOMER)))
                        .contentType(MediaType.APPLICATION_JSON).content(request(STORE)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn());
        assertThat(result.propertyNames()).containsExactlyInAnyOrder("storeId", "fulfillmentType",
                "fulfillmentConflict", "groups", "items", "totals", "availableCoupons", "unavailableCoupons",
                "memberCouponId", "usablePoints", "maxPointsAmount", "earliestPickupTime", "expectedShipDate");
        assertThat(result.toString()).doesNotContain("promotionDetail", "fullReductions", "activityId");
        assertThat(result.get("totals")).isEqualTo(json.readTree("""
                {"goodsAmount":100,"fullReductionAmount":12,"couponAmount":0,"promotionAmount":12,
                 "pointsUsed":0,"pointsAmount":0,"freightAmount":0,"payAmount":88}
                """));
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_order WHERE merchant_id = ? AND level IN ('PAY','SHOP','ITEM')
                """).param(MERCHANT).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE merchant_id = ? AND sku_id = ?")
                .params(MERCHANT, SKU).query(Integer.class).single()).isEqualTo(3);
        for (String table : List.of("ord_item_snapshot", "ord_order_operate_log", "mbr_member", "inv_stock_ledger",
                "store_pickup_slot_reservation", "sys_mq_outbox")) {
            assertThat(jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE merchant_id = ?")
                    .param(MERCHANT).query(Integer.class).single()).as(table).isZero();
        }
    }

    private JsonNode snapshot(long storeId) {
        OrderPreviewReqDTO request = json.readValue(request(storeId), OrderPreviewReqDTO.class);
        return MerchantContext.callAs(MERCHANT, () -> json.readTree(checkout
                .prepare(CUSTOMER, request, LocalDateTime.now(clock)).getQuote().getPromotionDetail()));
    }

    private String request(long storeId) {
        return """
                {"storeId":"%d","fulfillmentType":"PICKUP","items":[{"hqSkuId":"%d","qty":1}]}
                """.formatted(storeId, SKU);
    }

    private void seedSharedProduct() {
        jdbc.sql("UPDATE plat_merchant SET pickup_enabled = 1, inventory_mode = 'SHARED' WHERE id = ?")
                .param(MERCHANT).update();
        for (long location : List.of(STORE, OTHER_STORE, WAREHOUSE)) {
            boolean warehouse = location == WAREHOUSE;
            jdbc.sql("""
                    INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                        status, created_at, updated_at) VALUES (?, ?, ?, ?, '门店', ?, ?, 'ACTIVE', NOW(3), NOW(3))
                    """).params(location, MERCHANT, warehouse ? "WAREHOUSE" : "STORE", warehouse,
                    "store" + location, !warehouse).update();
        }
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, category_id, title, image_keys, detail_html,
                    fulfillment_type, status, created_at, updated_at)
                VALUES (?, ?, 'HQ', 1, '蛋糕', '[]', '', 'PICKUP_ONLY', 'ON_SALE', NOW(3), NOW(3))
                """).params(SKU, MERCHANT).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, spec_json, price, status, created_at, updated_at)
                VALUES (?, ?, ?, 'HQ', '{}', 100, 'ACTIVE', NOW(3), NOW(3))
                """).params(SKU, MERCHANT, SKU).update();
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 3, NOW(3), NOW(3))
                """).params(SKU, MERCHANT, WAREHOUSE, SKU).update();
    }
}
