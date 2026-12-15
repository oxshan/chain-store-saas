package com.chainstore.app.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 商户后台库存接口集成测试：出入库、批量初始库存、预警值、流水查询、幂等、权限与商户隔离（F6）。 */
class MerchantInventoryApiTest extends IntegrationTest {

    private static final String PASSWORD = "Passw0rd!";
    private static final AtomicLong SEQ = new AtomicLong(ThreadLocalRandom.current().nextLong(2_000_000L, 8_000_000L) * 1000);

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    PasswordEncoder encoder;

    private static long nextId() {
        return SEQ.incrementAndGet();
    }

    private static String randomPhone() {
        return "138" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    private long newMerchant() {
        long merchantId = nextId();
        ensureMerchant(merchantId);
        return merchantId;
    }

    private long newStore(long merchantId, String name) {
        long id = nextId();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, name, "S" + id).update();
        return id;
    }

    private String loginAs(long merchantId, String role, long... storeIds) throws Exception {
        String phone = randomPhone();
        long accountId = nextId();
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(accountId, phone, encoder.encode(PASSWORD), "员工" + phone.substring(7)).update();

        long staffId = nextId();
        boolean all = role.equals("OWNER") || role.equals("ADMIN");
        jdbc.sql("""
                INSERT INTO auth_merchant_staff (id, merchant_id, account_id, role, all_locations, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, merchantId, accountId, role, all).update();
        for (long storeId : storeIds) {
            jdbc.sql("""
                    INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(nextId(), merchantId, staffId, storeId).update();
        }
        MvcResult result = mvc.perform(post("/api/merchant/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"%s\",\"password\":\"%s\"}".formatted(phone, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode root = json.readTree(result.getResponse().getContentAsString());
        return "Bearer " + root.get("data").get("session").get("token").asString();
    }

    @Test
    void manualAdjustBatchInitWarnThresholdAndLedgerFlow() throws Exception {
        long merchantId = newMerchant();
        long store1 = newStore(merchantId, "静安寺烘焙坊");
        long store2 = newStore(merchantId, "新天地手作店");
        String ownerToken = loginAs(merchantId, "OWNER");
        long sku1 = nextId();
        long sku2 = nextId();

        // 1. 批量录入初始库存（带幂等头）
        String batchKey = UUID.randomUUID().toString();
        String batchBody = """
                {
                  "items": [
                    {"locationId": "%d", "skuId": "%d", "quantity": 10, "warnThreshold": 5},
                    {"locationId": "%d", "skuId": "%d", "quantity": 3, "warnThreshold": 5}
                  ]
                }
                """.formatted(store1, sku1, store2, sku2);

        MvcResult batchRes = mvc.perform(post("/api/merchant/v1/inventory/stocks/batch-init")
                        .header("Authorization", ownerToken)
                        .header("Idempotency-Key", batchKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.count").value(2))
                .andExpect(jsonPath("$.data.ledgers[0].reason").value("批量录入初始库存"))
                .andReturn();
        String batchBizNo = json.readTree(batchRes.getResponse().getContentAsString())
                .get("data").get("bizNo").asString();

        // 重复提交同一 Idempotency-Key，返回相同单号且不重复入库
        mvc.perform(post("/api/merchant/v1/inventory/stocks/batch-init")
                        .header("Authorization", ownerToken)
                        .header("Idempotency-Key", batchKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.bizNo").value(batchBizNo));

        // 2. 手工入库与手工出库
        String inKey = UUID.randomUUID().toString();
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", ownerToken)
                        .header("Idempotency-Key", inKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":5,"reason":"采购补货"}
                                """.formatted(store1, sku1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.changeQty").value(5))
                .andExpect(jsonPath("$.data.balanceAfter").value(15))
                .andExpect(jsonPath("$.data.locationName").value("静安寺烘焙坊"));

        // 手工出库超过可售库存 -> 152002
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", ownerToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_OUT","quantity":99,"reason":"报损"}
                                """.formatted(store1, sku1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(152002));

        // 正常手工出库 12 -> 余额 3（触发低库存预警：3 <= 5）
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", ownerToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_OUT","quantity":12,"reason":"门店调拨"}
                                """.formatted(store1, sku1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.changeQty").value(-12))
                .andExpect(jsonPath("$.data.balanceAfter").value(3));

        // 3. 修改预警值：无库存行时建可售 0 记录且不写流水
        long sku3 = nextId();
        mvc.perform(put("/api/merchant/v1/inventory/stocks/warn-threshold")
                        .header("Authorization", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","warnThreshold":8}
                                """.formatted(store1, sku3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].available").value(0))
                .andExpect(jsonPath("$.data[0].warnThreshold").value(8))
                .andExpect(jsonPath("$.data[0].lowStock").value(true));

        // 4. 库存列表：只看预警开关
        mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", ownerToken)
                        .param("locationId", String.valueOf(store1))
                        .param("lowStockOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].lowStock").value(true));

        // 5. 流水列表：按 bizNo 与 bizType 筛选，非法排序字段拒绝（100005）
        mvc.perform(get("/api/merchant/v1/inventory/ledgers")
                        .header("Authorization", ownerToken)
                        .param("bizNo", batchBizNo)
                        .param("bizType", "MANUAL_IN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2));

        mvc.perform(get("/api/merchant/v1/inventory/ledgers")
                        .header("Authorization", ownerToken)
                        .param("sort", "nonExistent,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100005));
    }

    @Test
    void rbacAndStoreScopeAreEnforcedForClerkAndStoreManager() throws Exception {
        long merchantId = newMerchant();
        long store1 = newStore(merchantId, "一店");
        long store2 = newStore(merchantId, "二店");
        String ownerToken = loginAs(merchantId, "OWNER");
        String manager1Token = loginAs(merchantId, "STORE_MANAGER", store1);
        String clerk1Token = loginAs(merchantId, "CLERK", store1);
        long sku1 = nextId();

        // 老板给两家店分别入库
        for (long storeId : new long[]{store1, store2}) {
            mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                            .header("Authorization", ownerToken)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":10,"reason":"初始化"}
                                    """.formatted(storeId, sku1)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        // 店员可读本店库存与流水，但写接口一律 403
        mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", clerk1Token)
                        .param("locationId", String.valueOf(store1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", clerk1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":1,"reason":"越权"}
                                """.formatted(store1, sku1)))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/merchant/v1/inventory/stocks/warn-threshold")
                        .header("Authorization", clerk1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","warnThreshold":5}
                                """.formatted(store1, sku1)))
                .andExpect(status().isForbidden());

        // 店长可操作本店，访问他店库存点返回 403
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", manager1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":5,"reason":"本店补货"}
                                """.formatted(store1, sku1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.balanceAfter").value(15));

        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", manager1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":5,"reason":"越权他店"}
                                """.formatted(store2, sku1)))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", manager1Token)
                        .param("locationId", String.valueOf(store2)))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/merchant/v1/inventory/ledgers")
                        .header("Authorization", manager1Token)
                        .param("locationId", String.valueOf(store2)))
                .andExpect(status().isForbidden());

        // 店长不传 locationId 时仅返回本店数据（他店不可见）
        MvcResult scopedStocks = mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", manager1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();
        assertThat(json.readTree(scopedStocks.getResponse().getContentAsString())
                .get("data").get("list").get(0).get("locationId").asString()).isEqualTo(String.valueOf(store1));
    }

    @Test
    void merchantIsolationPreventsCrossMerchantReadAndWrite() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long storeA = newStore(merchantA, "商户A门店");
        long storeB = newStore(merchantB, "商户B门店");
        String ownerA = loginAs(merchantA, "OWNER");
        String ownerB = loginAs(merchantB, "OWNER");
        long sharedSku = nextId();

        // 商户 B 入库 50
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", ownerB)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":50,"reason":"B入库"}
                                """.formatted(storeB, sharedSku)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 商户 A 查库存与流水都看不到商户 B 的记录
        mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mvc.perform(get("/api/merchant/v1/inventory/ledgers")
                        .header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        // 商户 A 在自己的门店给同 SKU 入库 10，不影响商户 B
        mvc.perform(post("/api/merchant/v1/inventory/stocks/adjust")
                        .header("Authorization", ownerA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":10,"reason":"A入库"}
                                """.formatted(storeA, sharedSku)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balanceAfter").value(10));

        // 商户 B 余额仍为 50
        mvc.perform(get("/api/merchant/v1/inventory/stocks")
                        .header("Authorization", ownerB)
                        .param("locationId", String.valueOf(storeB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].available").value(50));
    }
}
