package com.chainstore.app.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F3 门店、总分关系、自提时段规则与不可预约日期、C 端门店列表与时段查询集成测试（含商户隔离与门店范围越权）。
 */
@Timeout(30)
class StoreLocationControllerTest extends IntegrationTest {

    private static final long CHAIN_A = 3101L;
    private static final long CHAIN_B = 3102L;
    private static final long SINGLE_C = 3103L;
    private static final long SHARED_D = 3104L;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    StoreLocationApi storeLocationApi;
    @Autowired
    PickupSlotApi pickupSlotApi;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    Clock clock;

    @BeforeEach
    void setUp() {
        ensurePlan(93101L, "两店套餐", 2, 100);
        ensurePlan(93102L, "五店套餐", 5, 100);

        cleanupMerchant(CHAIN_A);
        cleanupMerchant(CHAIN_B);
        cleanupMerchant(SINGLE_C);
        cleanupMerchant(SHARED_D);

        ensureMerchantWithPlan(CHAIN_A, "CHAIN", "PER_STORE", false, 93101L);
        ensureMerchantWithPlan(CHAIN_B, "CHAIN", "PER_STORE", false, 93102L);
        ensureMerchantWithPlan(SINGLE_C, "SINGLE", "PER_STORE", true, 93102L);
        ensureMerchantWithPlan(SHARED_D, "CHAIN", "PER_STORE", false, 93102L);
    }

    private void ensurePlan(long id, String name, int maxStores, int maxProducts) {
        jdbc.sql("""
                INSERT INTO plat_plan (id, name, max_stores, max_products, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                ON DUPLICATE KEY UPDATE max_stores = VALUES(max_stores), max_products = VALUES(max_products)
                """).params(id, name, maxStores, maxProducts).update();
    }

    private void ensureMerchantWithPlan(long id, String businessMode, String inventoryMode, boolean locked, long planId) {
        ensureMerchant(id);
        jdbc.sql("""
                UPDATE plat_merchant
                SET business_mode = ?, inventory_mode = ?, inventory_mode_locked = ?, plan_id = ?,
                    status = 'ACTIVE', plan_expire_at = '2099-12-31 23:59:59'
                WHERE id = ?
                """).params(businessMode, inventoryMode, locked, planId, id).update();
        jdbc.sql("""
                INSERT IGNORE INTO plat_merchant_setting
                    (merchant_id, unpaid_cancel_minutes, auto_confirm_days, points_earn_per_yuan, points_per_yuan,
                     points_max_deduct_ratio, after_sale_days, pickup_overdue_days, signed_auto_confirm_days,
                     created_at, updated_at)
                VALUES (?, 15, 7, 1, 100, 50, 7, 0, 3, NOW(3), NOW(3))
                """).param(id).update();
    }

    private void cleanupMerchant(long merchantId) {
        jdbc.sql("DELETE FROM store_pickup_slot_reservation WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM store_pickup_slot_booking WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM store_pickup_blackout WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM store_pickup_slot_rule WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM store_branch_relation WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM store_location WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM auth_staff_location_relation WHERE merchant_id = ?").param(merchantId).update();
    }

    private long createStore(String token, String code, String name, String lat, String lng, boolean pickupEnabled) throws Exception {
        String body = """
                {
                  "type": "STORE",
                  "name": "%s",
                  "code": "%s",
                  "provinceCode": "310000",
                  "cityCode": "310100",
                  "districtCode": "310106",
                  "address": "愚园路 188 号",
                  "lat": %s,
                  "lng": %s,
                  "phone": "021-62881001",
                  "pickupEnabled": %s,
                  "businessHours": [
                    {"weekday": 1, "open": "09:00", "close": "21:30"}
                  ]
                }
                """.formatted(name, code, lat == null ? "null" : lat, lng == null ? "null" : lng, pickupEnabled);
        MvcResult result = mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode root = json.readTree(result.getResponse().getContentAsString());
        return root.get("data").get("id").asLong();
    }

    @Test
    void createStoreWritesBranchRelationEnforcesPlanQuotaAndSingleModeLimit() throws Exception {
        String ownerA = merchantToken(CHAIN_A, "OWNER");
        long s1 = createStore(ownerA, "S001", "静安寺烘焙坊", "31.2236", "121.4453", true);
        long s2 = createStore(ownerA, "S002", "新天地手作店", "31.2198", "121.4748", true);

        // 验证写入了总分关系树
        mvc.perform(get("/api/merchant/v1/branches/tree").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].branch.code").value("S001"))
                .andExpect(jsonPath("$.data[1].branch.code").value("S002"));

        // CHAIN_A 套餐上限 max_stores = 2，第三家门店被拦截（132005）
        mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","name":"第三店","code":"S003","pickupEnabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(132005));

        // 编码重复拦截（先扩容到 5 店套餐再测编码重复）
        jdbc.sql("UPDATE plat_merchant SET plan_id = 93102 WHERE id = ?").param(CHAIN_A).update();
        mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","name":"重复编码店","code":"S001","pickupEnabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(133003));

        // 单店模式：允许第一家门店，禁止仓库（132006），禁止第二家门店（132004）
        String ownerC = merchantToken(SINGLE_C, "OWNER");
        mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", ownerC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"WAREHOUSE","name":"单店仓","code":"W001"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(132006));

        createStore(ownerC, "S001", "单店唯一门店", "31.22", "121.45", true);
        mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", ownerC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","name":"第二家","code":"S002","pickupEnabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(132004));

        // 验证编辑和状态切换
        mvc.perform(put("/api/merchant/v1/locations/" + s1)
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"静安寺旗舰店","code":"S001","pickupEnabled":true,"productSyncMode":"MANUAL"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("静安寺旗舰店"))
                .andExpect(jsonPath("$.data.productSyncMode").value("MANUAL"));

        mvc.perform(patch("/api/merchant/v1/locations/" + s2 + "/status")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
    }

    @Test
    void lockingSharedInventoryModeAutoCreatesUniqueHqWarehouseThatCannotBeDisabled() throws Exception {
        String ownerD = merchantToken(SHARED_D, "OWNER");
        mvc.perform(put("/api/merchant/v1/settings")
                        .header("Authorization", ownerD)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inventoryMode": "SHARED",
                                  "expressEnabled": true,
                                  "pickupEnabled": true,
                                  "unpaidCancelMinutes": 15,
                                  "autoConfirmDays": 7,
                                  "pointsEarnPerYuan": 1,
                                  "pointsPerYuan": 100,
                                  "pointsMaxDeductRatio": 50,
                                  "afterSaleDays": 7,
                                  "pickupOverdueDays": 0,
                                  "signedAutoConfirmDays": 3
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        LocationInfo hq = MerchantContext.callAs(SHARED_D, () -> storeLocationApi.hqWarehouse().orElseThrow());
        assertThat(hq.getHqWarehouse()).isTrue();
        assertThat(hq.getPickupEnabled()).isFalse();

        // 总部仓不可停用（132007）
        mvc.perform(patch("/api/merchant/v1/locations/" + hq.getId() + "/status")
                        .header("Authorization", ownerD)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(132007));
    }

    @Test
    void merchantIsolationAndStoreScopePermissionsAreEnforced() throws Exception {
        String ownerA = merchantToken(CHAIN_A, "OWNER");
        String ownerB = merchantToken(CHAIN_B, "OWNER");
        long storeA1 = createStore(ownerA, "S001", "A一店", "31.22", "121.45", true);
        long storeA2 = createStore(ownerA, "S002", "A二店", "31.23", "121.46", true);
        long storeB1 = createStore(ownerB, "S001", "B一店", "31.22", "121.45", true);

        // 商户 A 读/改/停用/配置商户 B 的门店均返回 133001（不泄露存在性）
        mvc.perform(get("/api/merchant/v1/locations/" + storeB1).header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(133001));
        mvc.perform(put("/api/merchant/v1/locations/" + storeB1)
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"篡改","code":"S001","pickupEnabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(133001));
        mvc.perform(patch("/api/merchant/v1/locations/" + storeB1 + "/status")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(133001));
        mvc.perform(put("/api/merchant/v1/locations/" + storeB1 + "/pickup-slot-rules")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rules":[{"weekdays":[1],"startTime":"10:00","endTime":"12:00","slotMinutes":60,"capacityPerSlot":5}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(133001));

        // 门店范围隔离：给 CHAIN_A 的店长只分配 storeA1
        long managerId = ensureStaff(CHAIN_A, "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(9310101L, CHAIN_A, managerId, storeA1).update();
        String managerToken = merchantToken(CHAIN_A, "STORE_MANAGER");

        // 列表只看到 storeA1
        mvc.perform(get("/api/merchant/v1/locations").header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(String.valueOf(storeA1)));

        // 可配置本店自提规则
        mvc.perform(put("/api/merchant/v1/locations/" + storeA1 + "/pickup-slot-rules")
                        .header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rules":[{"weekdays":[1,2,3,4,5,6,7],"startTime":"10:00","endTime":"12:00","slotMinutes":60,"capacityPerSlot":5}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 访问他店 storeA2 -> 403
        mvc.perform(get("/api/merchant/v1/locations/" + storeA2).header("Authorization", managerToken))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/merchant/v1/locations/" + storeA2 + "/pickup-slot-rules")
                        .header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rules":[]}
                                """))
                .andExpect(status().isForbidden());

        // 店长没有 store:edit 权限 -> 新增门店 403
        mvc.perform(post("/api/merchant/v1/locations")
                        .header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","name":"越权店","code":"S999","pickupEnabled":true}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void mallLocationsSortedByDistanceAndPickupSlotsFilterBlackoutFullAndEarliest() throws Exception {
        String ownerB = merchantToken(CHAIN_B, "OWNER");
        // 用户位置：静安寺 (31.2236, 121.4453)
        long farStore = createStore(ownerB, "S001", "徐家汇店", "31.1950", "121.4370", true);     // ~3.2km
        long nearStore = createStore(ownerB, "S002", "静安寺店", "31.2240", "121.4460", true);    // ~80m
        long noCoordStore = createStore(ownerB, "S003", "无坐标店", null, null, true);            // null -> 排最后
        createStore(ownerB, "S004", "不支持自提店", "31.2236", "121.4453", false);                // 不返回
        long disabledStore = createStore(ownerB, "S005", "已停用店", "31.2236", "121.4453", true);
        mvc.perform(patch("/api/merchant/v1/locations/" + disabledStore + "/status")
                        .header("Authorization", ownerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk());

        String shop = shopCode(CHAIN_B);
        mvc.perform(get("/api/mall/v1/" + shop + "/locations")
                        .param("lat", "31.2236")
                        .param("lng", "121.4453"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].id").value(String.valueOf(nearStore)))
                .andExpect(jsonPath("$.data[1].id").value(String.valueOf(farStore)))
                .andExpect(jsonPath("$.data[2].id").value(String.valueOf(noCoordStore)))
                .andExpect(jsonPath("$.data[2].distanceMeters").isEmpty());

        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        LocalDate dayAfter = tomorrow.plusDays(1);

        // 配置时段规则（每天 09:00-12:00，每 1 小时一段，上限 1 单）与不可预约日期（dayAfter）
        mvc.perform(put("/api/merchant/v1/locations/" + nearStore + "/pickup-slot-rules")
                        .header("Authorization", ownerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rules":[{"weekdays":[1,2,3,4,5,6,7],"startTime":"09:00","endTime":"12:00","slotMinutes":60,"capacityPerSlot":1}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        MvcResult blackoutRes = mvc.perform(post("/api/merchant/v1/locations/" + nearStore + "/pickup-blackouts")
                        .header("Authorization", ownerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"blackoutDate":"%s","reason":"设备维护"}
                                """.formatted(dayAfter)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long blackoutId = json.readTree(blackoutRes.getResponse().getContentAsString()).get("data").get("id").asLong();

        // 约满 tomorrow 10:00（上限 1）
        MerchantContext.runAs(CHAIN_B, () -> tx.executeWithoutResult(s ->
                pickupSlotApi.reserve(nearStore, tomorrow, LocalTime.of(10, 0), "ORD-FULL-1")));

        // tomorrow 09:00 remaining=1; 10:00 remaining=0; 11:00 remaining=1
        mvc.perform(get("/api/mall/v1/" + shop + "/locations/" + nearStore + "/pickup-slots")
                        .param("date", tomorrow.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].start").value("09:00:00"))
                .andExpect(jsonPath("$.data[0].remaining").value(1))
                .andExpect(jsonPath("$.data[1].start").value("10:00:00"))
                .andExpect(jsonPath("$.data[1].remaining").value(0))
                .andExpect(jsonPath("$.data[2].start").value("11:00:00"))
                .andExpect(jsonPath("$.data[2].remaining").value(1));

        // 传入提前预订时长 leadMinutes 覆盖到 tomorrow 10:30 之后 -> 09:00 与 10:00 不可选，只剩 11:00
        long minutesUntilTomorrow1030 = java.time.Duration.between(
                LocalDateTime.now(clock), LocalDateTime.of(tomorrow, LocalTime.of(10, 30))).toMinutes();
        mvc.perform(get("/api/mall/v1/" + shop + "/locations/" + nearStore + "/pickup-slots")
                        .param("date", tomorrow.toString())
                        .param("leadMinutes", String.valueOf(minutesUntilTomorrow1030)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].start").value("11:00:00"));

        // 店休日 dayAfter -> 无可选时段
        mvc.perform(get("/api/mall/v1/" + shop + "/locations/" + nearStore + "/pickup-slots")
                        .param("date", dayAfter.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 删除店休日后 dayAfter 恢复 3 个时段
        mvc.perform(delete("/api/merchant/v1/locations/" + nearStore + "/pickup-blackouts/" + blackoutId)
                        .header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/mall/v1/" + shop + "/locations/" + nearStore + "/pickup-slots")
                        .param("date", dayAfter.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));
    }
}
