package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.service.CheckoutItemSnapshotService;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.product.api.dto.SellableSku;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(30)
class CheckoutItemSnapshotIntegrationTest extends IntegrationTest {

    @Autowired
    CheckoutItemSnapshotService service;
    @Autowired
    OrderCheckoutService checkout;
    @Autowired
    ItemSnapshotMapper snapshots;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    Clock clock;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cartFromAnotherStoreUsesHqOrCurrentCopyAtCheckout(boolean shared) throws Exception {
        long merchant = shared ? 117601L : 117602L;
        long customer = merchant * 10;
        long first = merchant * 100;
        long second = first + 1;
        long warehouse = first + 2;
        long hq = first + 10;
        String shop = shopCode(merchant);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = ?, pickup_enabled = 1 WHERE id = ?")
                .params(shared ? "SHARED" : "PER_STORE", merchant).update();
        location(merchant, first, false);
        location(merchant, second, false);
        product(merchant, hq, 0, 0, "总部蛋糕", 900);
        if (shared) {
            location(merchant, warehouse, true);
            stock(merchant, warehouse, hq);
        } else {
            product(merchant, hq + 1, first, hq, "甲店蛋糕", 1000);
            product(merchant, hq + 2, second, hq, "乙店蛋糕", 1200);
            stock(merchant, first, hq + 1);
            stock(merchant, second, hq + 2);
        }
        long sourceOption = (shared ? hq : hq + 1) * 10;
        String body = """
                {"storeId":"%d","hqSkuId":"%d","qty":2,"options":[{"optionId":"%d","value":"生日快乐 🎂"}]}
                """.formatted(first, hq, sourceOption);
        var response = mvc.perform(post("/api/mall/v1/{shop}/cart/items", shop)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(customer)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn().getResponse();
        long cartId = Long.parseLong(json.readTree(response.getContentAsString()).at("/data/validItems/0/id").asString());
        var request = new OrderPreviewReqDTO();
        request.setStoreId(second);
        request.setCartItemIds(List.of(cartId));
        request.setFulfillmentType(OrderFulfillmentType.PICKUP);

        MerchantContext.runAs(merchant, () -> {
            CheckoutItemBO item = checkout.prepare(customer, request, LocalDateTime.now(clock)).getItems().getFirst();
            long actual = shared ? hq : hq + 2;
            assertThat(item.getSku().getSkuId()).isEqualTo(actual);
            long id = save(item);
            var row = snapshots.selectById(id);
            assertThat(row.getTitle()).isEqualTo(shared ? "总部蛋糕" : "乙店蛋糕");
            assertThat(row.getPrice()).isEqualTo(shared ? 900L : 1200L);
            assertThat(json.readTree(row.getSpecJson())).isEqualTo(json.readTree("{\"尺寸\":\"6寸\"}"));
            assertThat(json.readTree(row.getOptionsJson())).isEqualTo(json.readTree("""
                    [{"optionId":%d,"name":"生日牌","type":"TEXT","value":"生日快乐 🎂"}]
                    """.formatted(actual * 10)));
            assertThat(save(new CheckoutItemBO(null, item.getSku(), 1, item.getOptions()))).isEqualTo(id);
            item.getOptions().getFirst().setValue("另一个生日牌");
            assertThat(save(item)).isNotEqualTo(id);
            assertThat(snapshots.selectCount(null)).isEqualTo(2);
            assertThat(snapshots.selectById(id).getOptionsJson()).isEqualTo(row.getOptionsJson());
        });
    }

    @Test
    void sameContentIsIndependentAndCannotBeReadChangedOrDeletedAcrossMerchants() {
        long original = MerchantContext.callAs(117603L, () -> save(plainItem()));
        MerchantContext.runAs(117604L, () -> {
            long own = save(plainItem());
            assertThat(own).isNotEqualTo(original);
            assertThat(snapshots.selectById(original)).isNull();
            var change = ItemSnapshot.builder().price(1L).build();
            change.setId(original);
            assertThat(snapshots.updateById(change)).isZero();
            assertThat(snapshots.deleteById(original)).isZero();
            assertThat(save(plainItem())).isEqualTo(own);
        });
        MerchantContext.runAs(117603L, () -> {
            assertThat(snapshots.selectById(original).getPrice()).isEqualTo(500L);
            assertThat(save(plainItem())).isEqualTo(original);
        });
    }

    @Test
    void requiresOuterTransactionAndRollsBackWithIt() {
        MerchantContext.runAs(117605L, () -> {
            assertThatThrownBy(() -> service.getOrCreate(plainItem()))
                    .isInstanceOf(IllegalTransactionStateException.class);
            transactions.executeWithoutResult(status -> {
                long id = service.getOrCreate(plainItem());
                assertThat(snapshots.selectById(id).getPrice()).isEqualTo(500L);
                status.setRollbackOnly();
            });
            assertThat(snapshots.selectCount(null)).isZero();
        });
    }

    private long save(CheckoutItemBO item) {
        return transactions.execute(status -> service.getOrCreate(item));
    }

    private CheckoutItemBO plainItem() {
        var sku = SellableSku.builder().title("面包").imageKey("").specText("").spec(Map.of())
                .originalPrice(0L).price(500L).sevenDayReturn(false).presaleLeadMinutes(0).build();
        return new CheckoutItemBO(null, sku, 1, List.of());
    }

    private void location(long merchant, long id, boolean warehouse) {
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, ?, ?, '门店', ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchant, warehouse ? "WAREHOUSE" : "STORE", warehouse, "store" + id, !warehouse).update();
    }

    private void product(long merchant, long id, long store, long source, String title, int price) {
        String owner = source == 0 ? "HQ" : "BRANCH";
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id,
                    title, image_keys, detail_html, fulfillment_type, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 1, ?, '[]', '', 'PICKUP_ONLY', 'ON_SALE', NOW(3), NOW(3))
                """).params(id, merchant, owner, store, source, title).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                    spec_json, spec_text, price, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, '{"尺寸":"6寸"}', '6寸', ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchant, id, owner, store, source, price).update();
        jdbc.sql("""
                INSERT INTO prd_option (id, merchant_id, product_id, name, type, required, choices, created_at, updated_at)
                VALUES (?, ?, ?, '生日牌', 'TEXT', 1, '[]', NOW(3), NOW(3))
                """).params(id * 10, merchant, id).update();
    }

    private void stock(long merchant, long location, long sku) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 3, NOW(3), NOW(3))
                """).params(sku, merchant, location, sku).update();
    }
}
