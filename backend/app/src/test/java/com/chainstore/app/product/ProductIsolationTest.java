package com.chainstore.app.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.product.api.ProductQueryApi;
import com.chainstore.product.api.SellableSkuApi;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** 商户隔离：商户 A 读不到、改不了、删不了商户 B 的分类和商品；C 端和跨模块接口也只看到当前商户的。 */
class ProductIsolationTest extends ProductTestSupport {

    private static final long A = 8511L;
    private static final long B = 8512L;

    @Autowired
    ProductQueryApi queryApi;
    @Autowired
    SellableSkuApi sellableSkuApi;

    private long categoryB;
    private JsonNode productB;

    @BeforeEach
    void setUp() throws Exception {
        setUpMerchant(A, 10);
        setUpMerchant(B, 10);
        useSharedInventory(A);
        useSharedInventory(B);
        categoryB = createCategory(B, "B 的分类", 0);
        productB = createProduct(B, cake(categoryB, "B 的蛋糕"));
    }

    @Test
    void merchantCannotSeeOrChangeAnotherMerchantsCategories() throws Exception {
        assertThat(data(getAs(CATEGORIES, owner(A)))).isEmpty();
        putJson(CATEGORIES + "/" + categoryB, owner(A), Map.of("name", "改名")).andExpect(jsonPath("$.code").value(143002));
        mvc.perform(delete(CATEGORIES + "/" + categoryB).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(143002));
        // 不能把子分类挂到别的商户的分类下，也不能用别的商户的分类建商品
        postJson(CATEGORIES, owner(A), Map.of("name", "子", "parentId", categoryB)).andExpect(jsonPath("$.code").value(143002));
        postJson(HQ, owner(A), cake(categoryB, "A 的蛋糕")).andExpect(jsonPath("$.code").value(143002));
        assertThat(data(getAs(CATEGORIES, owner(B))).get(0).get("name").asString()).isEqualTo("B 的分类");
    }

    @Test
    void merchantCannotSeeOrChangeAnotherMerchantsProducts() throws Exception {
        String id = productB.get("id").asString();
        long skuB = productB.get("skus").get(0).get("id").asLong();
        assertThat(data(getAs(HQ, owner(A))).get("total").asLong()).isZero();
        getAs(HQ + "/" + id, owner(A)).andExpect(jsonPath("$.code").value(143001));

        long categoryA = createCategory(A, "A 的分类", 0);
        putJson(HQ + "/" + id, owner(A), cake(categoryA, "篡改")).andExpect(jsonPath("$.code").value(143001));
        // 用 B 的 SKU ID 更新 A 自己的商品也不行
        JsonNode productA = createProduct(A, cake(categoryA, "A 的蛋糕"));
        Map<String, Object> body = cake(categoryA, "A 的蛋糕");
        body.put("skus", List.of(sku(skuB, Map.of("尺寸", "6寸"), 1, 0)));
        putJson(HQ + "/" + productA.get("id").asString(), owner(A), body).andExpect(jsonPath("$.code").value(143003));

        JsonNode result = data(patchJson(HQ + "/status", owner(A), Map.of("ids", List.of(id), "status", "OFF_SHELF")));
        assertThat(result.get("updatedCount").asInt()).isZero();

        JsonNode stillB = data(getAs(HQ + "/" + id, owner(B)));
        assertThat(stillB.get("title").asString()).isEqualTo("B 的蛋糕");
        assertThat(stillB.get("status").asString()).isEqualTo("ON_SALE");
        assertThat(stillB.get("skus").get(0).get("price").asLong()).isEqualTo(19800);
    }

    @Test
    void mallAndCrossModuleQueriesOnlySeeTheShopsOwnProducts() throws Exception {
        long hqProductB = productB.get("id").asLong();
        long hqSkuB = productB.get("skus").get(0).get("id").asLong();

        mvc.perform(get("/api/mall/v1/" + shopCode(A) + "/products/" + hqProductB).param("locationId", "1"))
                .andExpect(jsonPath("$.code").value(143001));
        JsonNode listA = data(mvc.perform(get("/api/mall/v1/" + shopCode(A) + "/products").param("locationId", "1")));
        assertThat(listA.get("list")).isEmpty();
        JsonNode listB = data(mvc.perform(get("/api/mall/v1/" + shopCode(B) + "/products").param("locationId", "1")));
        assertThat(listB.get("list")).hasSize(1);

        MerchantContext.runAs(A, () -> {
            assertThat(queryApi.detail(1L, hqProductB)).isEmpty();
            assertThat(queryApi.listByHqProductIds(1L, List.of(hqProductB))).isEmpty();
            assertThat(queryApi.categories()).isEmpty();
            assertThat(sellableSkuApi.resolve(List.of(hqSkuB), 1L)).isEmpty();
        });
        MerchantContext.runAs(B, () -> assertThat(sellableSkuApi.resolve(List.of(hqSkuB), 1L)).containsOnlyKeys(hqSkuB));
    }

    @Test
    void crossModuleQueriesRequireMerchantContext() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> queryApi.categories())
                .satisfies(e -> assertThat(rootOf(e)).isInstanceOf(MissingMerchantContextException.class));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sellableSkuApi.resolve(List.of(1L), 1L))
                .satisfies(e -> assertThat(rootOf(e)).isInstanceOf(MissingMerchantContextException.class));
    }

    private static Throwable rootOf(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }
}
