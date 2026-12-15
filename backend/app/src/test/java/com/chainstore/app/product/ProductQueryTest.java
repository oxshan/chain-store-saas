package com.chainstore.app.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.FreightTemplateUsageChecker;
import com.chainstore.product.api.ProductQueryApi;
import com.chainstore.product.api.SellableSkuApi;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.product.api.event.SellableSkusAdded;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** C 端商品查询与跨模块解析：共享库存取总部商品，独立库存取门店副本；上下架、价格、分页、分类筛选（F5 ①）。 */
class ProductQueryTest extends ProductTestSupport {

    private static final long M = 8521L;
    private static final long STORE_1 = 8521001L;
    private static final long STORE_2 = 8521002L;

    @Autowired
    ProductQueryApi queryApi;
    @Autowired
    SellableSkuApi sellableSkuApi;
    @Autowired
    List<FreightTemplateUsageChecker> usageCheckers;

    private long category;

    @BeforeEach
    void setUp() throws Exception {
        setUpMerchant(M, 50);
        skusAdded.events.clear();
        category = createCategory(M, "蛋糕", 0);
    }

    private String mall(String path) {
        return "/api/mall/v1/" + shopCode(M) + path;
    }

    @Test
    void sharedInventoryUsesHqProductsForEveryStore() throws Exception {
        useSharedInventory(M);
        JsonNode hq = createProduct(M, cake(category, "共享蛋糕"));
        long hqId = hq.get("id").asLong();
        long hqSku = hq.get("skus").get(0).get("id").asLong();

        for (long store : List.of(STORE_1, STORE_2)) {
            JsonNode detail = data(mvc.perform(get(mall("/products/" + hqId)).param("locationId", String.valueOf(store))));
            assertThat(detail.get("productId").asLong()).isEqualTo(hqId);
            assertThat(detail.get("minPrice").asLong()).isEqualTo(19800);
            assertThat(detail.get("minOriginalPrice").asLong()).isEqualTo(23800);
            assertThat(detail.get("specs").get(0).get("values").get(1).asString()).isEqualTo("8寸");
            assertThat(detail.get("skus").get(0).get("hqSkuId").asLong()).isEqualTo(hqSku);
            assertThat(detail.get("skus").get(0).get("skuId").asLong()).isEqualTo(hqSku);
            assertThat(detail.get("options").get(0).get("name").asString()).isEqualTo("蜡烛");
            assertThat(detail.get("detailHtml").asString()).isEqualTo("<p>新鲜现做</p>");
        }

        MerchantContext.runAs(M, () -> {
            SellableSku sku = sellableSkuApi.resolve(List.of(hqSku, hqSku, 42L), STORE_1).get(hqSku);
            assertThat(sku.getSkuId()).isEqualTo(hqSku);
            assertThat(sku.getProductId()).isEqualTo(hqId);
            assertThat(sku.getPrice()).isEqualTo(19800);
            assertThat(sku.getOnSale()).isTrue();
            assertThat(sku.getSpecText()).isEqualTo("6寸");
            assertThat(sku.getPresaleLeadMinutes()).isEqualTo(240);
            assertThat(sku.getOptions()).hasSize(1);
        });

        // 总部下架：C 端看不到，解析仍返回但 onSale = false
        patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(String.valueOf(hqId)), "status", "OFF_SHELF"));
        mvc.perform(get(mall("/products/" + hqId)).param("locationId", String.valueOf(STORE_1)))
                .andExpect(jsonPath("$.code").value(143001));
        MerchantContext.runAs(M, () -> {
            assertThat(sellableSkuApi.resolve(List.of(hqSku), STORE_1).get(hqSku).getOnSale()).isFalse();
            assertThat(queryApi.detail(STORE_1, hqId)).isEmpty();
        });
    }

    @Test
    void perStoreInventoryUsesTheStoresCopy() throws Exception {
        JsonNode hq = createProduct(M, cake(category, "门店蛋糕"));
        long hqId = hq.get("id").asLong();
        long hqSku6 = hq.get("skus").get(0).get("id").asLong();
        long copy1 = insertBranchCopy(M, hqId, STORE_1, "ON_SALE", 1000);
        insertBranchCopy(M, hqId, STORE_2, "OFF_SHELF", 0);

        // 门店 1：副本价（门店改过价 +10 元）
        JsonNode detail = data(mvc.perform(get(mall("/products/" + hqId)).param("locationId", String.valueOf(STORE_1))));
        assertThat(detail.get("hqProductId").asLong()).isEqualTo(hqId);
        assertThat(detail.get("productId").asLong()).isEqualTo(copy1);
        assertThat(detail.get("minPrice").asLong()).isEqualTo(20800);
        assertThat(detail.get("skus").get(0).get("hqSkuId").asLong()).isEqualTo(hqSku6);
        assertThat(detail.get("skus").get(0).get("skuId").asLong()).isEqualTo(copyIdOf(hqSku6, STORE_1));
        // 门店 2：副本下架；门店 3：没有副本
        mvc.perform(get(mall("/products/" + hqId)).param("locationId", String.valueOf(STORE_2))).andExpect(jsonPath("$.code").value(143001));
        mvc.perform(get(mall("/products/" + hqId)).param("locationId", "3")).andExpect(jsonPath("$.code").value(143001));

        MerchantContext.runAs(M, () -> {
            Map<Long, SellableSku> s1 = sellableSkuApi.resolve(List.of(hqSku6), STORE_1);
            assertThat(s1.get(hqSku6).getSkuId()).isEqualTo(copyIdOf(hqSku6, STORE_1));
            assertThat(s1.get(hqSku6).getHqProductId()).isEqualTo(hqId);
            assertThat(s1.get(hqSku6).getPrice()).isEqualTo(20800);
            assertThat(s1.get(hqSku6).getOnSale()).isTrue();
            assertThat(sellableSkuApi.resolve(List.of(hqSku6), STORE_2).get(hqSku6).getOnSale()).isFalse();
            assertThat(sellableSkuApi.resolve(List.of(hqSku6), 3L)).isEmpty();
            assertThat(queryApi.listByHqProductIds(STORE_1, List.of(hqId))).extracting(ProductCard::getProductId).containsExactly(copy1);
        });

        // 总部下架 → 副本即使是上架状态也不可买
        patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(String.valueOf(hqId)), "status", "OFF_SHELF"));
        assertThat(data(mvc.perform(get(mall("/products")).param("locationId", String.valueOf(STORE_1)))).get("list")).isEmpty();
        MerchantContext.runAs(M, () -> assertThat(sellableSkuApi.resolve(List.of(hqSku6), STORE_1).get(hqSku6).getOnSale()).isFalse());
    }

    @Test
    void listPagesByCursorAndFiltersByCategory() throws Exception {
        useSharedInventory(M);
        long sub = createCategory(M, "生日蛋糕", category);
        long bread = createCategory(M, "面包", 0);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Map<String, Object> body = cake(i < 3 ? sub : bread, "商品" + i);
            body.put("sort", i == 4 ? 0 : 10);
            ids.add(createProduct(M, body).get("id").asLong());
        }
        // 下架的商品不出现
        JsonNode off = createProduct(M, cake(sub, "下架"));
        patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(off.get("id").asString()), "status", "OFF_SHELF"));

        List<Long> seen = new ArrayList<>();
        String cursor = null;
        do {
            var request = get(mall("/products")).param("locationId", "1").param("pageSize", "2");
            if (cursor != null) {
                request = request.param("cursor", cursor);
            }
            JsonNode page = data(mvc.perform(request));
            page.get("list").forEach(card -> seen.add(card.get("hqProductId").asLong()));
            cursor = page.get("hasMore").asBoolean() ? page.get("nextCursor").asString() : null;
        } while (cursor != null);
        // sort 小的在前，同 sort 按总部商品 ID 倒序
        assertThat(seen).containsExactly(ids.get(4), ids.get(3), ids.get(2), ids.get(1), ids.get(0));

        JsonNode cakes = data(mvc.perform(get(mall("/products")).param("locationId", "1").param("categoryId", String.valueOf(category))));
        assertThat(cakes.get("list")).hasSize(3);
        JsonNode categories = data(mvc.perform(get(mall("/categories"))));
        assertThat(categories.get(0).get("children").get(0).get("name").asString()).isEqualTo("生日蛋糕");

        mvc.perform(get(mall("/products")).param("locationId", "1").param("cursor", "not-a-cursor!"))
                .andExpect(jsonPath("$.code").value(100006));
    }

    @Test
    void freightTemplateUsageCountsHqProductsNotCopies() throws Exception {
        String template = """
                {"name":"全国","chargeType":"BY_PIECE","freeThresholdAmount":0,"rules":[
                  {"regionCodes":[],"isDefault":true,"firstUnit":1,"firstFeeAmount":1000,"additionalUnit":1,"additionalFeeAmount":500,"deliverable":true}]}""";
        long templateId = data(postJson("/api/merchant/v1/freight-templates", owner(M), template)).get("id").asLong();
        Map<String, Object> body = cake(category, "快递蛋糕");
        body.put("fulfillmentType", "BOTH");
        body.put("freightTemplateId", String.valueOf(templateId));
        long hqId = createProduct(M, body).get("id").asLong();
        insertBranchCopy(M, hqId, STORE_1, "ON_SALE", 0);
        insertBranchCopy(M, hqId, STORE_2, "ON_SALE", 0);

        MerchantContext.runAs(M, () -> assertThat(usageCheckers.stream().mapToLong(c -> c.countUsages(templateId)).sum()).isEqualTo(1));
        // 删除模板被拒绝，提示 1 个商品使用
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/merchant/v1/freight-templates/" + templateId)
                .header("Authorization", owner(M))).andExpect(jsonPath("$.code").value(172001));
    }

    @Test
    void sharedInventoryNotifiesNewHqSkusForTheHqWarehouse() throws Exception {
        useSharedInventory(M);
        // 还没有总部仓：不通知
        createProduct(M, cake(category, "无仓"));
        assertThat(skusAdded.events).isEmpty();

        storeLocations.hqWarehouses.put(M, 9001L);
        JsonNode created = createProduct(M, cake(category, "有仓"));
        assertThat(skusAdded.events).hasSize(1);
        SellableSkusAdded event = skusAdded.events.get(0);
        assertThat(event.getHqProductId()).isEqualTo(created.get("id").asLong());
        assertThat(event.getSkus()).hasSize(2).allSatisfy(s -> {
            assertThat(s.getLocationId()).isEqualTo(9001L);
            assertThat(s.getSkuId()).isEqualTo(s.getHqSkuId());
        });

        // 修改时只通知新增的 SKU
        Map<String, Object> body = cake(category, "有仓");
        body.put("skus", List.of(sku(created.get("skus").get(0).get("id").asLong(), Map.of("尺寸", "6寸"), 19800, 0),
                sku(null, Map.of("尺寸", "10寸"), 36800, 0)));
        JsonNode updated = data(putJson(HQ + "/" + created.get("id").asString(), owner(M), body));
        assertThat(skusAdded.events).hasSize(2);
        long newSku = updated.get("skus").get(2).get("id").asLong();
        assertThat(skusAdded.events.get(1).getSkus()).singleElement().satisfies(s -> assertThat(s.getHqSkuId()).isEqualTo(newSku));

        // 独立库存模式下新建总部商品不通知（副本 SKU 在下发时通知）
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = 'PER_STORE' WHERE id = ?").param(M).update();
        createProduct(M, cake(category, "独立"));
        assertThat(skusAdded.events).hasSize(2);
    }
}
