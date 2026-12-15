package com.chainstore.app.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 门店商品维护、店长门店隔离、恢复跟随总部与同步策略收紧。 */
class BranchProductAndPolicyTest extends ProductTestSupport {

    private static final long M = 4020L;
    private static final long B1 = 40201L;
    private static final long B2 = 40202L;

    @BeforeEach
    void setUp() {
        setUpMerchant(M, 100);
        addBranch(M, B1, "S01", "静安店");
        addBranch(M, B2, "S02", "徐汇店");
    }

    @Test
    void storeManagerIsScopedToAssignedBranchAndAllowedPolicyFields() throws Exception {
        assignStaffLocation(M, "STORE_MANAGER", B1);
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "招牌千层"));
        long hqId = hq.get("id").asLong();
        long sku6 = hq.get("skus").get(0).get("id").asLong();

        data(postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        drainSyncOutbox(M);

        String manager = withRole(M, "STORE_MANAGER");
        // 店长只能看到自己被分配的静安店
        JsonNode locs = data(getAs(BRANCH + "/locations", manager));
        assertThat(locs).hasSize(1);
        assertThat(locs.get(0).get("locationId").asLong()).isEqualTo(B1);

        long b1CopyId = data(getAs(BRANCH + "?locationId=" + B1, manager)).get("list").get(0).get("id").asLong();
        long b2CopyId = data(getAs(BRANCH + "?locationId=" + B2, owner(M))).get("list").get(0).get("id").asLong();

        // 店长查别的门店列表 → 403；读/改别的门店副本 → 143004（按不存在处理，不泄露）
        getAs(BRANCH + "?locationId=" + B2, manager).andExpect(status().isForbidden());
        getAs(BRANCH + "/" + b2CopyId, manager).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(143006));
        putJson(BRANCH + "/" + b2CopyId, manager, Map.of("status", "OFF_SHELF"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(143006));

        // 默认策略只允许改 price / status：改 title 被拒绝（142008）
        putJson(BRANCH + "/" + b1CopyId, manager, Map.of("title", "越权改标题"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142008));

        // 改售价成功，记录覆盖字段并写审计日志
        JsonNode updated = data(putJson(BRANCH + "/" + b1CopyId, manager,
                Map.of("skus", List.of(Map.of("hqSkuId", sku6, "price", 20500)))));
        assertThat(updated.get("overriddenFields")).hasSize(1);
        assertThat(updated.get("overriddenFields").get(0).asString()).isEqualTo("price");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE merchant_id = ? AND action = 'BRANCH_PRODUCT_PRICE_CHANGE'")
                .params(M).query(Long.class).single()).isEqualTo(1L);

        // 总部下架时门店不能自行上架（142009）
        data(putJson(BRANCH + "/" + b1CopyId, manager, Map.of("status", "OFF_SHELF")));
        data(patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(hqId), "status", "OFF_SHELF")));
        putJson(BRANCH + "/" + b1CopyId, manager, Map.of("status", "ON_SALE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142009));
    }

    @Test
    void followHqRestoresSelectedOrAllFieldsAndBranchDetailHtmlIsSanitized() throws Exception {
        data(putJson(SYNC_POLICY, owner(M), Map.of(
                "branchEditableFields", List.of("price", "status", "title", "detail_html"),
                "autoDistributeNew", false)));
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "法式慕斯"));
        long hqId = hq.get("id").asLong();
        long sku6 = hq.get("skus").get(0).get("id").asLong();

        data(postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1))));
        drainSyncOutbox(M);

        long copyId = data(getAs(BRANCH + "?locationId=" + B1, owner(M))).get("list").get(0).get("id").asLong();
        JsonNode edited = data(putJson(BRANCH + "/" + copyId, owner(M), Map.of(
                "title", "门店标题",
                "detailHtml", "<p>本店手工</p><script>alert(1)</script><img src=\"https://img.example.com/a.jpg\" onerror=\"alert(2)\">",
                "skus", List.of(Map.of("hqSkuId", sku6, "price", 23000)))));
        assertThat(edited.get("detailHtml").asString()).doesNotContain("script").doesNotContain("onerror").contains("本店手工");

        // 只恢复 title：price 仍保留门店值
        JsonNode partial = data(postJson(BRANCH + "/" + copyId + "/follow-hq", owner(M), Map.of("fields", List.of("title"))));
        assertThat(partial.get("title").asString()).isEqualTo("法式慕斯");
        assertThat(partial.get("skus").get(0).get("price").asLong()).isEqualTo(23000L);

        // 全部恢复
        JsonNode all = data(postJson(BRANCH + "/" + copyId + "/follow-hq", owner(M), Map.of()));
        assertThat(all.get("skus").get(0).get("price").asLong()).isEqualTo(19800L);
        assertThat(all.get("detailHtml").asString()).isEqualTo("<p>新鲜现做</p>");
        assertThat(all.get("overriddenFields")).isEmpty();
    }

    @Test
    void tighteningPolicySupportsKeepAndRestoreHqAndAutoDistributeNew() throws Exception {
        // 默认策略
        JsonNode def = data(getAs(SYNC_POLICY, owner(M)));
        assertThat(def.get("autoDistributeNew").asBoolean()).isFalse();

        // 开启 title 可改 + 新建自动下发
        data(putJson(SYNC_POLICY, owner(M), Map.of(
                "branchEditableFields", List.of("price", "status", "title"),
                "autoDistributeNew", true)));

        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "自动下发蛋糕"));
        long hqId = hq.get("id").asLong();
        long sku6 = hq.get("skus").get(0).get("id").asLong();
        assertThat(hq.get("syncTaskId").asLong()).isPositive();
        assertThat(drainSyncOutbox(M)).isEqualTo(2);

        long b1CopyId = data(getAs(BRANCH + "?locationId=" + B1, owner(M))).get("list").get(0).get("id").asLong();
        data(putJson(BRANCH + "/" + b1CopyId, owner(M), Map.of(
                "title", "门店自定义名",
                "skus", List.of(Map.of("hqSkuId", sku6, "price", 24000)))));

        // 查询被门店改过 title 的统计
        JsonNode stats = data(getAs(SYNC_POLICY + "/overrides?fields=title", owner(M)));
        assertThat(stats.get("locationCount").asInt()).isEqualTo(1);
        assertThat(stats.get("productCount").asInt()).isEqualTo(1);

        // 先用 KEEP 收紧 title：不生成强制任务，保留门店现值，禁止继续改 title
        JsonNode kept = data(putJson(SYNC_POLICY, owner(M), Map.of(
                "branchEditableFields", List.of("price", "status"),
                "autoDistributeNew", true,
                "revokedFieldAction", "KEEP")));
        assertThat(kept.get("forceTaskId").isNull()).isTrue();
        assertThat(data(getAs(BRANCH + "/" + b1CopyId, owner(M))).get("title").asString()).isEqualTo("门店自定义名");
        putJson(BRANCH + "/" + b1CopyId, owner(M), Map.of("title", "再改一次"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142008));

        // 重新放开再以 RESTORE_HQ 收紧 title：生成强制覆盖任务，只恢复 title，price 保持门店值
        data(putJson(SYNC_POLICY, owner(M), Map.of(
                "branchEditableFields", List.of("price", "status", "title"),
                "autoDistributeNew", true)));
        JsonNode restored = data(putJson(SYNC_POLICY, owner(M), Map.of(
                "branchEditableFields", List.of("price", "status"),
                "autoDistributeNew", false,
                "revokedFieldAction", "RESTORE_HQ")));
        assertThat(restored.get("forceTaskId").asLong()).isPositive();
        assertThat(drainSyncOutbox(M)).isEqualTo(1);

        JsonNode after = data(getAs(BRANCH + "/" + b1CopyId, owner(M)));
        assertThat(after.get("title").asString()).isEqualTo("自动下发蛋糕");
        assertThat(after.get("skus").get(0).get("price").asLong()).isEqualTo(24000L);
        assertThat(after.get("overriddenFields")).hasSize(1);
        assertThat(after.get("overriddenFields").get(0).asString()).isEqualTo("price");
    }
}
