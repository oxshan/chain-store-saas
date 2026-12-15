package com.chainstore.app.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 总部商品库：分类、商品 / SKU / 加购项的保存规则、上下架、套餐上限、详情清洗、图片上传（F5 ①）。 */
class HqProductCatalogTest extends ProductTestSupport {

    private static final long M = 8501L;

    @BeforeEach
    void setUp() {
        setUpMerchant(M, 3);
    }

    // ---------- 分类 ----------

    @Test
    void categoriesAreTwoLevelTreeAndCannotBeDeletedWhileInUse() throws Exception {
        long cake = createCategory(M, "蛋糕", 0);
        long birthday = createCategory(M, "生日蛋糕", cake);
        long bread = createCategory(M, "面包", 0);

        // 第三级被拒绝
        postJson(CATEGORIES, owner(M), Map.of("name", "三级", "parentId", birthday))
                .andExpect(jsonPath("$.code").value(142004));
        // 有子分类的分类不能挂到别的分类下
        putJson(CATEGORIES + "/" + cake, owner(M), Map.of("name", "蛋糕", "parentId", bread))
                .andExpect(jsonPath("$.code").value(142004));

        createProduct(M, cake(birthday, "海盐芝士蛋糕"));
        JsonNode tree = data(getAs(CATEGORIES, owner(M)));
        assertThat(tree).hasSize(2);
        assertThat(tree.get(0).get("name").asString()).isEqualTo("蛋糕");
        assertThat(tree.get(0).get("children").get(0).get("id").asLong()).isEqualTo(birthday);
        assertThat(tree.get(0).get("children").get(0).get("productCount").asInt()).isEqualTo(1);

        mvc.perform(delete(CATEGORIES + "/" + cake).header("Authorization", owner(M))).andExpect(jsonPath("$.code").value(142005));
        mvc.perform(delete(CATEGORIES + "/" + birthday).header("Authorization", owner(M)))
                .andExpect(jsonPath("$.code").value(142006)).andExpect(jsonPath("$.msg").value("分类下还有 1 个商品，不能删除"));
        mvc.perform(delete(CATEGORIES + "/" + bread).header("Authorization", owner(M))).andExpect(jsonPath("$.code").value(0));
        assertThat(data(getAs(CATEGORIES, owner(M)))).hasSize(1);
    }

    // ---------- 商品 ----------

    @Test
    void createAndGetProductWithSkusAndOptions() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        JsonNode created = createProduct(M, cake(category, "柑橘伯爵鲜奶生日蛋糕"));

        assertThat(created.get("status").asString()).isEqualTo("ON_SALE");
        assertThat(created.get("contentVersion").asInt()).isEqualTo(1);
        assertThat(created.get("freightTemplateId").isNull()).isTrue();
        assertThat(created.get("skus")).hasSize(2);
        assertThat(created.get("skus").get(0).get("specText").asString()).isEqualTo("6寸");
        assertThat(created.get("skus").get(0).get("price").asLong()).isEqualTo(19800);
        assertThat(created.get("skus").get(0).get("price").isNumber()).isTrue();
        assertThat(created.get("skus").get(0).get("id").isString()).isTrue();
        assertThat(created.get("options").get(0).get("choices").get(1).asString()).isEqualTo("数字蜡烛");

        JsonNode page = data(getAs(HQ + "?status=ON_SALE", owner(M)));
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode row = page.get("list").get(0);
        assertThat(row.get("minPrice").asLong()).isEqualTo(19800);
        assertThat(row.get("maxPrice").asLong()).isEqualTo(26800);
        assertThat(row.get("activeSkuCount").asInt()).isEqualTo(2);
        assertThat(row.get("specSummary").asString()).isEqualTo("尺寸 2");
        assertThat(row.get("categoryName").asString()).isEqualTo("蛋糕");
        assertThat(data(getAs(HQ + "?status=OFF_SHELF", owner(M))).get("total").asLong()).isZero();
        assertThat(data(getAs(HQ + "?keyword=伯爵", owner(M))).get("total").asLong()).isEqualTo(1);
        assertThat(data(getAs(HQ + "?keyword=不存在", owner(M))).get("total").asLong()).isZero();
    }

    @Test
    void multiDimensionSpecKeepsItsOrder() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        Map<String, Object> body = cake(category, "双规格蛋糕");
        // 「口味」字节序排在「尺寸」前面，MySQL JSON 会重排键；返回时必须仍是「尺寸、口味」
        body.put("skus", List.of(
                sku(null, new java.util.LinkedHashMap<>(Map.of("尺寸", "6寸")) {{ put("口味", "海盐橘子"); }}, 19800, 0),
                sku(null, new java.util.LinkedHashMap<>(Map.of("尺寸", "6寸")) {{ put("口味", "伯爵红茶"); }}, 20800, 0)));
        JsonNode created = createProduct(M, body);
        JsonNode spec = created.get("skus").get(1).get("spec");
        assertThat(spec.propertyNames()).containsExactly("尺寸", "口味");
        assertThat(created.get("skus").get(1).get("specText").asString()).isEqualTo("6寸 / 伯爵红茶");
    }

    @Test
    void invalidProductsAreRejected() throws Exception {
        long category = createCategory(M, "蛋糕", 0);

        Map<String, Object> express = cake(category, "快递蛋糕");
        express.put("fulfillmentType", "BOTH");
        postJson(HQ, owner(M), express).andExpect(jsonPath("$.code").value(140005));
        express.put("freightTemplateId", "123456789");
        postJson(HQ, owner(M), express).andExpect(jsonPath("$.code").value(173001));

        Map<String, Object> dup = cake(category, "重复规格");
        dup.put("skus", List.of(sku(null, Map.of("尺寸", "6寸"), 100, 0), sku(null, Map.of("尺寸", "6寸"), 200, 0)));
        postJson(HQ, owner(M), dup).andExpect(jsonPath("$.code").value(140003)).andExpect(jsonPath("$.msg").value("规格组合「6寸」重复"));

        Map<String, Object> mixed = cake(category, "规格项不一致");
        mixed.put("skus", List.of(sku(null, Map.of("尺寸", "6寸"), 100, 0), sku(null, Map.of("口味", "原味"), 200, 0)));
        postJson(HQ, owner(M), mixed).andExpect(jsonPath("$.code").value(140004));

        Map<String, Object> noChoices = cake(category, "加购项没有可选值");
        noChoices.put("options", List.of(Map.of("name", "蜡烛", "type", "SELECT", "required", true, "choices", List.of())));
        postJson(HQ, owner(M), noChoices).andExpect(jsonPath("$.code").value(140006));

        Map<String, Object> zeroPrice = cake(category, "零元");
        zeroPrice.put("skus", List.of(sku(null, Map.of(), 0, 0)));
        postJson(HQ, owner(M), zeroPrice).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].message").value("售价至少 0.01 元"));

        Map<String, Object> badImage = cake(category, "别人的图");
        badImage.put("imageKeys", List.of("product/999/" + "ab".repeat(16) + ".jpg"));
        postJson(HQ, owner(M), badImage).andExpect(jsonPath("$.code").value(140001));

        Map<String, Object> noCategory = cake(987654321L, "没有分类");
        postJson(HQ, owner(M), noCategory).andExpect(jsonPath("$.code").value(143002));

        assertThat(data(getAs(HQ, owner(M))).get("total").asLong()).isZero();
    }

    @Test
    void expressProductNeedsAnExistingFreightTemplate() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        String template = """
                {"name":"全国","chargeType":"BY_PIECE","freeThresholdAmount":0,"rules":[
                  {"regionCodes":[],"isDefault":true,"firstUnit":1,"firstFeeAmount":1000,"additionalUnit":1,"additionalFeeAmount":500,"deliverable":true}]}""";
        long templateId = data(postJson("/api/merchant/v1/freight-templates", owner(M), template)).get("id").asLong();
        Map<String, Object> body = cake(category, "快递饼干");
        body.put("fulfillmentType", "EXPRESS_ONLY");
        body.put("freightTemplateId", String.valueOf(templateId));
        JsonNode created = createProduct(M, body);
        assertThat(created.get("freightTemplateId").asLong()).isEqualTo(templateId);

        // 改成仅自提时清空运费模板
        body.put("fulfillmentType", "PICKUP_ONLY");
        JsonNode updated = data(putJson(HQ + "/" + created.get("id").asString(), owner(M), body));
        assertThat(updated.get("freightTemplateId").isNull()).isTrue();
    }

    @Test
    void updateReplacesSkusAndOptionsAndBumpsVersion() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        JsonNode created = createProduct(M, cake(category, "蛋糕"));
        String id = created.get("id").asString();
        long sku6 = created.get("skus").get(0).get("id").asLong();
        long sku8 = created.get("skus").get(1).get("id").asLong();

        Map<String, Object> body = cake(category, "蛋糕（新）");
        // 6 寸改价，去掉 8 寸，新增 10 寸；加购项换成生日牌文字
        body.put("skus", new ArrayList<>(List.of(sku(sku6, Map.of("尺寸", "6寸"), 20800, 23800),
                sku(null, Map.of("尺寸", "10寸"), 36800, 0))));
        body.put("options", List.of(Map.of("name", "生日牌", "type", "TEXT", "required", false)));
        JsonNode updated = data(putJson(HQ + "/" + id, owner(M), body));

        assertThat(updated.get("title").asString()).isEqualTo("蛋糕（新）");
        assertThat(updated.get("contentVersion").asInt()).isEqualTo(2);
        assertThat(updated.get("skus")).hasSize(3);
        Map<Long, JsonNode> skus = new java.util.HashMap<>();
        updated.get("skus").forEach(s -> skus.put(s.get("id").asLong(), s));
        assertThat(skus.get(sku6).get("price").asLong()).isEqualTo(20800);
        assertThat(skus.get(sku6).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(skus.get(sku8).get("status").asString()).isEqualTo("DISABLED");
        assertThat(updated.get("options")).hasSize(1);
        assertThat(updated.get("options").get(0).get("type").asString()).isEqualTo("TEXT");
        assertThat(updated.get("options").get(0).get("choices")).isEmpty();

        // 改价写审计日志
        String detail = jdbc.sql("SELECT detail FROM sys_audit_log WHERE merchant_id = ? AND action = 'PRODUCT_PRICE_CHANGE'")
                .param(M).query(String.class).single();
        assertThat(detail).contains("\"oldPrice\": \"19800\"").contains("\"newPrice\": \"20800\"");

        // 别的商品的 SKU ID 不能拿来用
        JsonNode other = createProduct(M, cake(category, "另一个"));
        body.put("skus", List.of(sku(other.get("skus").get(0).get("id").asLong(), Map.of("尺寸", "6寸"), 100, 0)));
        putJson(HQ + "/" + id, owner(M), body).andExpect(jsonPath("$.code").value(143003));
        // 全部停用不允许
        Map<String, Object> disabled = sku(sku6, Map.of("尺寸", "6寸"), 100, 0);
        disabled.put("status", "DISABLED");
        body.put("skus", List.of(disabled));
        putJson(HQ + "/" + id, owner(M), body).andExpect(jsonPath("$.code").value(140007));
    }

    @Test
    void batchStatusOnlyCountsRealChanges() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        String a = createProduct(M, cake(category, "A")).get("id").asString();
        String b = createProduct(M, cake(category, "B")).get("id").asString();

        JsonNode result = data(patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(a, b, "123"), "status", "OFF_SHELF")));
        assertThat(result.get("updatedCount").asInt()).isEqualTo(2);
        result = data(patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(a), "status", "OFF_SHELF")));
        assertThat(result.get("updatedCount").asInt()).isZero();
        assertThat(data(getAs(HQ + "/" + a, owner(M))).get("status").asString()).isEqualTo("OFF_SHELF");
        assertThat(data(getAs(HQ + "?status=OFF_SHELF", owner(M))).get("total").asLong()).isEqualTo(2);
    }

    @Test
    void planLimitCountsHqProductsOnly() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        long first = createProduct(M, cake(category, "1")).get("id").asLong();
        createProduct(M, cake(category, "2"));
        createProduct(M, cake(category, "3"));
        // 门店副本不占套餐名额
        insertBranchCopy(M, first, 77L, "ON_SALE", 0);
        postJson(HQ, owner(M), cake(category, "4")).andExpect(jsonPath("$.code").value(142003))
                .andExpect(jsonPath("$.msg").value("商品数已达套餐上限（3 个），请联系平台升级套餐"));
    }

    @Test
    void detailHtmlIsSanitized() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        Map<String, Object> body = cake(category, "XSS");
        body.put("detailHtml", """
                <p onclick="alert(1)" style="color:red">好吃<script>alert('x')</script></p>
                <img src="javascript:alert(1)"><img src="https://cdn.example.com/a.jpg" onerror="alert(2)" alt="图">
                <a href="javascript:alert(3)">坏链接</a><a href="https://example.com">好链接</a>
                <iframe src="https://evil.example"></iframe><svg onload="alert(4)"></svg>""");
        String html = createProduct(M, body).get("detailHtml").asString();
        assertThat(html).doesNotContain("script", "onclick", "onerror", "onload", "javascript:", "iframe", "svg", "style=");
        assertThat(html).contains("<p>好吃</p>", "<img src=\"https://cdn.example.com/a.jpg\" alt=\"图\">", "好链接",
                "href=\"https://example.com\"");
    }

    @Test
    void presignIssuesKeysScopedToTheMerchant() throws Exception {
        JsonNode upload = data(postJson("/api/merchant/v1/files/presign", owner(M),
                Map.of("contentType", "image/png", "contentLength", 1024)));
        String key = upload.get("key").asString();
        assertThat(key).matches("product/" + M + "/[0-9a-f]{32}\\.png");
        assertThat(upload.get("url").asString()).contains("test-public");
        assertThat(upload.get("contentLength").isNumber()).isTrue();

        postJson("/api/merchant/v1/files/presign", owner(M), Map.of("contentType", "image/gif", "contentLength", 1024))
                .andExpect(jsonPath("$.code").value(140002));
        postJson("/api/merchant/v1/files/presign", owner(M), Map.of("contentType", "image/png", "contentLength", 6_000_000))
                .andExpect(jsonPath("$.code").value(100001));

        // 签发的 key 可以用在商品上，主图默认取第一张
        long category = createCategory(M, "蛋糕", 0);
        Map<String, Object> body = cake(category, "有图");
        body.put("imageKeys", List.of(key));
        JsonNode created = createProduct(M, body);
        assertThat(created.get("mainImageKey").asString()).isEqualTo(key);
        assertThat(created.get("mainImageUrl").asString()).contains(key);
        assertThat(created.get("imageUrls").get(0).asString()).contains(key);
    }

    @Test
    void storeManagerCannotEditHqProducts() throws Exception {
        long category = createCategory(M, "蛋糕", 0);
        postJson(HQ, withRole(M, "STORE_MANAGER"), cake(category, "店长新建")).andExpect(status().isForbidden());
        getAs(HQ, withRole(M, "STORE_MANAGER")).andExpect(status().isForbidden());
        postJson(CATEGORIES, withRole(M, "STORE_MANAGER"), Map.of("name", "x")).andExpect(status().isForbidden());
        getAs(HQ, withRole(M, "ADMIN")).andExpect(status().isOk());
    }
}
