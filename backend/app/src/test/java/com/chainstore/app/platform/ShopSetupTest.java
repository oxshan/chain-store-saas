package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * F18 开店初始化引导集成测试：单店 / 连锁全流程、共享库存自动建总部仓与永久锁定、并发锁定、C 端筹备中状态、权限与商户隔离。
 */
class ShopSetupTest extends PlatformTestSupport {

    private static final String BASE = "/api/merchant/v1/shop-setup";
    private static final String FREIGHT_BASE = "/api/merchant/v1/freight-templates";

    private static String quickFreightBody(String name) {
        return """
                {
                  "name": "%s",
                  "chargeType": "BY_PIECE",
                  "freeThresholdAmount": 9900,
                  "rules": [
                    {
                      "regionCodes": [],
                      "isDefault": true,
                      "firstUnit": 1,
                      "firstFeeAmount": 800,
                      "additionalUnit": 1,
                      "additionalFeeAmount": 200,
                      "deliverable": true
                    }
                  ]
                }
                """.formatted(name);
    }

    private void insertActiveStore(long merchantId, long id, String code, String name, String phone, String address) {
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, phone, address,
                    pickup_enabled, status, created_at, updated_at, deleted)
                VALUES (?, ?, 'STORE', 0, ?, ?, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3), 0)
                """).params(id, merchantId, name, code, phone, address).update();
    }

    private long countHqWarehouses(long merchantId) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM store_location
                WHERE merchant_id = ? AND type = 'WAREHOUSE' AND is_hq_warehouse = 1 AND deleted = 0
                """).param(merchantId).query(Long.class).single();
    }

    @Test
    void singleStoreFullFlowAndMallPreparingTransition() throws Exception {
        long planId = createPlan(unique("单店版"), 2, 100);
        JsonNode opened = openMerchant(randomPhone(), "橘子单店", "SINGLE", planId);
        long merchantId = Long.parseLong(opened.get("merchantId").asString());
        String shopCode = opened.get("shopCode").asString();
        String token = ownerTokenOf(merchantId);

        // 1. 刚开通：单店已有默认门店且库存模式已锁定，但未配履约方式 -> completed=false，C 端筹备中
        mvc.perform(get(BASE + "/progress").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.businessMode").value("SINGLE"))
                .andExpect(jsonPath("$.data.inventoryMode").value("PER_STORE"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(true))
                .andExpect(jsonPath("$.data.activeStoreCount").value(1))
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.currentStep").value("FULFILLMENT"));

        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.setupCompleted").value(false));

        // 2. 第 1 步：修改店铺名称
        mvc.perform(jsonBody(put(BASE + "/business-info"), """
                {"name":"橘子手作烘焙","logoKey":null}
                """).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shopName").value("橘子手作烘焙"));

        // 3. 第 3 步：仅开启自提 -> 无需运费模板，直接完成开店引导
        mvc.perform(jsonBody(put(BASE + "/fulfillment"), """
                {"expressEnabled":false,"pickupEnabled":true}
                """).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.currentStep").isEmpty());

        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("橘子手作烘焙"))
                .andExpect(jsonPath("$.data.setupCompleted").value(true));

        // 4. 改开快递发货 -> 需要运费模板，恢复未完成状态；创建快捷运费模板后重新完成
        mvc.perform(jsonBody(put(BASE + "/fulfillment"), """
                {"expressEnabled":true,"pickupEnabled":true}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.currentStep").value("FREIGHT_TEMPLATE"));

        mvc.perform(jsonBody(post(FREIGHT_BASE), quickFreightBody("全国统一运费")).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get(BASE + "/progress").header("Authorization", token))
                .andExpect(jsonPath("$.data.freightTemplateCount").value(1))
                .andExpect(jsonPath("$.data.completed").value(true));

        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(jsonPath("$.data.setupCompleted").value(true));
    }

    @Test
    void chainStoreSharedInventoryLocksOnceAndAutoCreatesHqWarehouse() throws Exception {
        long planId = createPlan(unique("连锁版"), 20, 500);
        JsonNode opened = openMerchant(randomPhone(), "橘子连锁", "CHAIN", planId);
        long merchantId = Long.parseLong(opened.get("merchantId").asString());
        String shopCode = opened.get("shopCode").asString();
        String token = ownerTokenOf(merchantId);

        // 刚开通：连锁商户无默认门店、库存模式未锁定
        mvc.perform(get(BASE + "/progress").header("Authorization", token))
                .andExpect(jsonPath("$.data.businessMode").value("CHAIN"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(false))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(false))
                .andExpect(jsonPath("$.data.activeStoreCount").value(0))
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.currentStep").value("INVENTORY_MODE"));

        // 锁定共享库存模式 -> 自动创建总部仓
        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), """
                {"inventoryMode":"SHARED"}
                """).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.inventoryMode").value("SHARED"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(true))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(true))
                .andExpect(jsonPath("$.data.currentStep").value("FULFILLMENT"));

        assertThat(countHqWarehouses(merchantId)).isEqualTo(1);

        // 重复提交相同模式：幂等，不产生第二个总部仓
        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), """
                {"inventoryMode":"SHARED"}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(true));
        assertThat(countHqWarehouses(merchantId)).isEqualTo(1);

        // 尝试改成独立库存：永久锁定，返回 112004
        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), """
                {"inventoryMode":"PER_STORE"}
                """).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(112004));

        // 履约全关拒绝（112005）
        mvc.perform(jsonBody(put(BASE + "/fulfillment"), """
                {"expressEnabled":false,"pickupEnabled":false}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(112005));

        // 开启快递+自提
        mvc.perform(jsonBody(put(BASE + "/fulfillment"), """
                {"expressEnabled":true,"pickupEnabled":true}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.currentStep").value("STORE"));

        // C 端仍筹备中（缺门店和运费模板）
        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(jsonPath("$.data.setupCompleted").value(false));

        // 创建 1 家门店 + 1 个运费模板 -> 完成开店
        insertActiveStore(merchantId, merchantId * 10 + 1, "S001", "静安寺烘焙坊", "400-820-6688", "上海市静安区南京西路1688号");
        mvc.perform(jsonBody(post(FREIGHT_BASE), quickFreightBody("全国统一运费")).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get(BASE + "/progress").header("Authorization", token))
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.activeStoreCount").value(1))
                .andExpect(jsonPath("$.data.primaryStore.name").value("静安寺烘焙坊"));

        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(jsonPath("$.data.setupCompleted").value(true))
                .andExpect(jsonPath("$.data.contactPhone").value("400-820-6688"))
                .andExpect(jsonPath("$.data.contactAddress").value("上海市静安区南京西路1688号"));
    }

    @Test
    void chainStorePerStoreModeDoesNotCreateHqWarehouse() throws Exception {
        long planId = createPlan(unique("连锁独立版"), 20, 500);
        JsonNode opened = openMerchant(randomPhone(), "独立库存连锁", "CHAIN", planId);
        long merchantId = Long.parseLong(opened.get("merchantId").asString());
        String token = ownerTokenOf(merchantId);

        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), """
                {"inventoryMode":"PER_STORE"}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.inventoryMode").value("PER_STORE"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(true))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(false));

        assertThat(countHqWarehouses(merchantId)).isZero();

        // 锁定后不可改为 SHARED
        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), """
                {"inventoryMode":"SHARED"}
                """).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(112004));
    }

    @Test
    void concurrentInventoryModeLockLetsOneModeWinAndAtMostOneHqWarehouse() throws Exception {
        long planId = createPlan(unique("并发连锁版"), 20, 500);
        JsonNode opened = openMerchant(randomPhone(), "并发锁定连锁", "CHAIN", planId);
        long merchantId = Long.parseLong(opened.get("merchantId").asString());
        String token = ownerTokenOf(merchantId);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<JsonNode>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String mode = i % 2 == 0 ? "SHARED" : "PER_STORE";
                Callable<JsonNode> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    String resp = mvc.perform(jsonBody(post(BASE + "/inventory-mode"),
                                    "{\"inventoryMode\":\"" + mode + "\"}")
                                    .header("Authorization", token))
                            .andReturn().getResponse().getContentAsString();
                    return json.readTree(resp);
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<String> winningModes = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                JsonNode res = future.get(30, TimeUnit.SECONDS);
                int code = res.get("code").asInt();
                assertThat(code).isIn(0, 112004);
                if (code == 0) {
                    winningModes.add(res.get("data").get("inventoryMode").asString());
                }
            }
            assertThat(winningModes).isNotEmpty();
            String finalMode = winningModes.getFirst();
            assertThat(winningModes).containsOnly(finalMode);
            if ("SHARED".equals(finalMode)) {
                assertThat(countHqWarehouses(merchantId)).isEqualTo(1);
            } else {
                assertThat(countHqWarehouses(merchantId)).isZero();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void merchantIsolationAndPermissions() throws Exception {
        long planId = createPlan(unique("隔离测试版"), 10, 100);
        JsonNode openedA = openMerchant(randomPhone(), "商户A", "CHAIN", planId);
        JsonNode openedB = openMerchant(randomPhone(), "商户B", "CHAIN", planId);
        long merchantA = Long.parseLong(openedA.get("merchantId").asString());
        long merchantB = Long.parseLong(openedB.get("merchantId").asString());
        String shopCodeA = openedA.get("shopCode").asString();
        String shopCodeB = openedB.get("shopCode").asString();
        String tokenA = ownerTokenOf(merchantA);
        String tokenB = ownerTokenOf(merchantB);

        // 商户 A 完成全部开店配置
        mvc.perform(jsonBody(post(BASE + "/inventory-mode"), "{\"inventoryMode\":\"SHARED\"}")
                        .header("Authorization", tokenA))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(jsonBody(put(BASE + "/fulfillment"), "{\"expressEnabled\":true,\"pickupEnabled\":true}")
                        .header("Authorization", tokenA))
                .andExpect(jsonPath("$.code").value(0));
        insertActiveStore(merchantA, merchantA * 10 + 1, "S001", "A门店", "13800000001", "A地址");
        mvc.perform(jsonBody(post(FREIGHT_BASE), quickFreightBody("A运费")).header("Authorization", tokenA))
                .andExpect(jsonPath("$.code").value(0));

        // 商户 A 已完成；商户 B 仍未完成，且看不到 A 的门店、总部仓、运费模板
        mvc.perform(get(BASE + "/progress").header("Authorization", tokenA))
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.activeStoreCount").value(1))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(true))
                .andExpect(jsonPath("$.data.freightTemplateCount").value(1));

        mvc.perform(get(BASE + "/progress?merchantId=" + merchantA).header("Authorization", tokenB))
                .andExpect(jsonPath("$.data.shopCode").value(shopCodeB))
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(false))
                .andExpect(jsonPath("$.data.activeStoreCount").value(0))
                .andExpect(jsonPath("$.data.hasHqWarehouse").value(false))
                .andExpect(jsonPath("$.data.freightTemplateCount").value(0));

        mvc.perform(get("/api/mall/v1/" + shopCodeA + "/shop")).andExpect(jsonPath("$.data.setupCompleted").value(true));
        mvc.perform(get("/api/mall/v1/" + shopCodeB + "/shop")).andExpect(jsonPath("$.data.setupCompleted").value(false));

        // 权限：店长/店员可读进度，但不能修改；未登录和平台 token 401
        long permMerchant = 7501L;
        ensureMerchant(permMerchant);
        for (String role : new String[] {"STORE_MANAGER", "CLERK"}) {
            String roleToken = merchantToken(permMerchant, role);
            mvc.perform(get(BASE + "/progress").header("Authorization", roleToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
            mvc.perform(jsonBody(put(BASE + "/business-info"), "{\"name\":\"越权改名\"}")
                            .header("Authorization", roleToken))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
            mvc.perform(jsonBody(post(BASE + "/inventory-mode"), "{\"inventoryMode\":\"SHARED\"}")
                            .header("Authorization", roleToken))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
            mvc.perform(jsonBody(put(BASE + "/fulfillment"), "{\"expressEnabled\":true,\"pickupEnabled\":false}")
                            .header("Authorization", roleToken))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
        }

        mvc.perform(get(BASE + "/progress")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/progress").header("Authorization", platformToken())).andExpect(status().isUnauthorized());

        // Logo 上传预签名：合法图片返回 key/url/viewUrl，非法类型返回 112010
        mvc.perform(jsonBody(post(BASE + "/logo-upload-url"), """
                {"contentType":"image/png","size":1024}
                """).header("Authorization", tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.key").isNotEmpty())
                .andExpect(jsonPath("$.data.url").isNotEmpty())
                .andExpect(jsonPath("$.data.viewUrl").isNotEmpty());
        mvc.perform(jsonBody(post(BASE + "/logo-upload-url"), """
                {"contentType":"application/pdf","size":1024}
                """).header("Authorization", tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(112010));
    }
}
