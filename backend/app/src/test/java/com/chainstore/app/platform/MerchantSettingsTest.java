package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantInfoApi;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 商户后台的店铺设置：读写、库存模式只能设置一次、角色限制、商户隔离。 */
class MerchantSettingsTest extends PlatformTestSupport {

    private static final String SETTINGS = "/api/merchant/v1/settings";
    private static final long A = 7401L;
    private static final long B = 7402L;

    @Autowired
    MerchantSettingApi settingApi;
    @Autowired
    MerchantInfoApi infoApi;
    @Autowired
    TransactionTemplate tx;

    /** 模块间调用的方式：在某个商户的上下文里读当前商户的设置。 */
    private MerchantSettings settingsOf(long merchantId) {
        return MerchantContext.callAs(merchantId, settingApi::current);
    }

    @BeforeEach
    void reset() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM plat_merchant_setting WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = 'PER_STORE', inventory_mode_locked = 0, express_enabled = 0, "
                + "pickup_enabled = 0 WHERE id IN (?, ?)").params(A, B).update();
    }

    private static String body(boolean express, boolean pickup, String inventoryMode, int unpaidCancelMinutes) {
        return """
                {"expressEnabled":%s,"pickupEnabled":%s,"inventoryMode":%s,"unpaidCancelMinutes":%d,"autoConfirmDays":10,
                 "pointsEarnPerYuan":2,"pointsPerYuan":200,"pointsMaxDeductRatio":30,"afterSaleDays":15,
                 "pickupOverdueDays":2,"signedAutoConfirmDays":5}
                """.formatted(express, pickup, inventoryMode == null ? "null" : "\"" + inventoryMode + "\"", unpaidCancelMinutes);
    }

    private Map<String, Object> merchantRow(long id) {
        return jdbc.sql("SELECT inventory_mode, inventory_mode_locked, express_enabled, pickup_enabled FROM plat_merchant WHERE id = ?")
                .param(id).query().singleRow();
    }

    @Test
    void newMerchantSeesDefaults() throws Exception {
        mvc.perform(get(SETTINGS).header("Authorization", merchantToken(A)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shopCode").value(shopCode(A)))
                .andExpect(jsonPath("$.data.businessMode").value("CHAIN"))
                .andExpect(jsonPath("$.data.inventoryMode").value("PER_STORE"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(false))
                .andExpect(jsonPath("$.data.expressEnabled").value(false))
                .andExpect(jsonPath("$.data.pickupEnabled").value(false))
                .andExpect(jsonPath("$.data.unpaidCancelMinutes").value(15))
                .andExpect(jsonPath("$.data.autoConfirmDays").value(7))
                .andExpect(jsonPath("$.data.pointsEarnPerYuan").value(1))
                .andExpect(jsonPath("$.data.pointsPerYuan").value(100))
                .andExpect(jsonPath("$.data.pointsMaxDeductRatio").value(50))
                .andExpect(jsonPath("$.data.afterSaleDays").value(7))
                .andExpect(jsonPath("$.data.pickupOverdueDays").value(0))
                .andExpect(jsonPath("$.data.signedAutoConfirmDays").value(3));
    }

    @Test
    void updateChangesOnlyTheCallersMerchant() throws Exception {
        mvc.perform(jsonBody(put(SETTINGS), body(true, false, null, 30)).header("Authorization", merchantToken(A)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.expressEnabled").value(true))
                .andExpect(jsonPath("$.data.pickupEnabled").value(false))
                .andExpect(jsonPath("$.data.unpaidCancelMinutes").value(30))
                .andExpect(jsonPath("$.data.pointsPerYuan").value(200))
                // 没传库存模式：保持未锁定，以后还能设置
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(false));

        assertThat(settingsOf(A)).isEqualTo(new MerchantSettings(30, 10, 2, 200, 30, 15, 2, 5, true, false, InventoryMode.PER_STORE, false));
        // 商户 B 完全不受影响：配置仍是默认值，履约开关没变
        assertThat(settingsOf(B)).isEqualTo(new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, false, InventoryMode.PER_STORE, false));
        assertThat(merchantRow(B)).containsEntry("express_enabled", false).containsEntry("pickup_enabled", false);
        mvc.perform(get(SETTINGS).header("Authorization", merchantToken(B)))
                .andExpect(jsonPath("$.data.shopCode").value(shopCode(B)))
                .andExpect(jsonPath("$.data.unpaidCancelMinutes").value(15))
                .andExpect(jsonPath("$.data.expressEnabled").value(false));
    }

    @Test
    void readOnlySettingsAreIsolatedAndKeepMerchantFlagsWhenConfigurationIsMissing() throws Exception {
        mvc.perform(jsonBody(put(SETTINGS), body(true, false, null, 33)).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(0));
        jdbc.sql("UPDATE plat_merchant SET pickup_enabled = 1, inventory_mode = 'SHARED', inventory_mode_locked = 1 WHERE id = ?")
                .param(B).update();

        assertThat(MerchantContext.callAs(B, settingApi::currentReadOnly))
                .isEqualTo(new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, true, InventoryMode.SHARED, true));
        assertThat(MerchantContext.callAs(A, settingApi::currentReadOnly))
                .isEqualTo(new MerchantSettings(33, 10, 2, 200, 30, 15, 2, 5, true, false, InventoryMode.PER_STORE, false));
        assertThat(jdbc.sql("SELECT merchant_id FROM plat_merchant_setting WHERE merchant_id IN (?, ?)")
                .params(A, B).query(Long.class).list()).containsExactly(A);
    }

    @Test
    void settingApiReadsTheCurrentMerchantAndSeesUpdatesImmediately() throws Exception {
        // 新商户：默认值
        assertThat(settingsOf(A)).isEqualTo(new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, false, InventoryMode.PER_STORE, false));
        assertThat(jdbc.sql("SELECT unpaid_cancel_minutes FROM plat_merchant_setting WHERE merchant_id = ?")
                .param(A).query(Integer.class).single()).isEqualTo(15);

        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "SHARED", 45)).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(0));
        // 修改后马上读：已经是新值（没有缓存旧值）
        assertThat(settingsOf(A)).isEqualTo(new MerchantSettings(45, 10, 2, 200, 30, 15, 2, 5, true, true, InventoryMode.SHARED, true));

        mvc.perform(jsonBody(put(SETTINGS), body(false, true, null, 20)).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(settingsOf(A).unpaidCancelMinutes()).isEqualTo(20);
        assertThat(settingsOf(A).expressEnabled()).isFalse();
    }

    @Test
    void settingAndInfoApisOnlySeeTheMerchantInContext() throws Exception {
        mvc.perform(jsonBody(put(SETTINGS), body(true, false, "SHARED", 33)).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(0));

        // 在 B 的上下文里读到的是 B 自己的设置，读不到 A 刚改的值
        assertThat(settingsOf(B)).isEqualTo(new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, false, InventoryMode.PER_STORE, false));
        assertThat(settingsOf(A).unpaidCancelMinutes()).isEqualTo(33);
        // 嵌套上下文：里层结束后回到外层的商户
        MerchantContext.runAs(A, () -> {
            assertThat(MerchantContext.callAs(B, settingApi::current).unpaidCancelMinutes()).isEqualTo(15);
            assertThat(settingApi.current().unpaidCancelMinutes()).isEqualTo(33);
        });

        assertThat(MerchantContext.callAs(A, infoApi::current))
                .isEqualTo(new CurrentMerchant(A, shopCode(A), "测试商户 " + A, BusinessMode.CHAIN));
        assertThat(MerchantContext.callAs(B, infoApi::current))
                .isEqualTo(new CurrentMerchant(B, shopCode(B), "测试商户 " + B, BusinessMode.CHAIN));
    }

    @Test
    void settingAndInfoApisRefuseToRunWithoutAMerchantContext() {
        assertThat(MerchantContext.get()).isNull();

        // 平台级表没有多租户过滤，所以这里必须自己拒绝，而不是返回"某个商户"的数据
        assertThatThrownBy(settingApi::current).isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(settingApi::currentReadOnly).isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(infoApi::current).isInstanceOf(MissingMerchantContextException.class);
        // 上下文里的商户不存在
        assertThatThrownBy(() -> MerchantContext.callAs(987654321L, settingApi::current))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.code()).isEqualTo(113003));
        assertThatThrownBy(() -> MerchantContext.callAs(987654321L, settingApi::currentReadOnly))
                .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.code()).isEqualTo(113003));
        assertThatThrownBy(() -> MerchantContext.callAs(987654321L, infoApi::current))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.code()).isEqualTo(113003));
        // 没有为不存在的商户补建配置行
        assertThat(jdbc.sql("SELECT COUNT(*) FROM plat_merchant_setting WHERE merchant_id = 987654321").query(Long.class).single()).isZero();
    }

    @Test
    void merchantIdInTheRequestIsIgnored() throws Exception {
        // 请求体、查询参数里塞别的商户 ID 都没用：商户只来自 token
        String forged = body(true, true, "SHARED", 99).replaceFirst("\\{", "{\"merchantId\":\"" + B + "\",\"id\":\"" + B + "\",");
        mvc.perform(jsonBody(put(SETTINGS + "?merchantId=" + B), forged).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.shopCode").value(shopCode(A)));

        assertThat(merchantRow(A)).containsEntry("inventory_mode", "SHARED").containsEntry("inventory_mode_locked", true);
        assertThat(merchantRow(B)).containsEntry("inventory_mode", "PER_STORE").containsEntry("inventory_mode_locked", false)
                .containsEntry("express_enabled", false);
        assertThat(settingsOf(B).unpaidCancelMinutes()).isEqualTo(15);
        mvc.perform(get(SETTINGS + "?merchantId=" + B).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.data.shopCode").value(shopCode(A)));
    }

    @Test
    void inventoryModeCanBeSetOnlyOnce() throws Exception {
        String token = merchantToken(A);
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "SHARED", 15)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.inventoryMode").value("SHARED"))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(true));

        // 已锁定：改成别的模式被拒绝，而且整次修改都不生效
        mvc.perform(jsonBody(put(SETTINGS), body(false, true, "PER_STORE", 60)).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(112004));
        assertThat(merchantRow(A)).containsEntry("inventory_mode", "SHARED").containsEntry("inventory_mode_locked", true)
                .containsEntry("express_enabled", true);
        assertThat(settingsOf(A).unpaidCancelMinutes()).isEqualTo(15);

        // 传相同的值、或不传，其他设置照常保存
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "SHARED", 20)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.unpaidCancelMinutes").value(20));
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, null, 25)).header("Authorization", token))
                .andExpect(jsonPath("$.data.inventoryMode").value("SHARED")).andExpect(jsonPath("$.data.unpaidCancelMinutes").value(25));
    }

    @Test
    void singleStoreMerchantIsLockedToPerStoreFromTheStart() throws Exception {
        long planId = createPlan(unique("单店版"), 1, 10);
        long merchantId = Long.parseLong(openMerchant(randomPhone(), "单店", "SINGLE", planId).get("merchantId").asString());
        String token = ownerTokenOf(merchantId);

        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "SHARED", 15)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(112004));
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "PER_STORE", 15)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.inventoryModeLocked").value(true));
    }

    @Test
    void concurrentAttemptsToSetDifferentInventoryModesLetExactlyOneWin() throws Exception {
        String token = merchantToken(A);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<JsonNode>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String mode = i % 2 == 0 ? "SHARED" : "PER_STORE";
                Callable<JsonNode> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    return json.readTree(mvc.perform(jsonBody(put(SETTINGS), body(true, true, mode, 15))
                            .header("Authorization", token)).andReturn().getResponse().getContentAsString());
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<String> winners = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                JsonNode response = future.get(30, TimeUnit.SECONDS);
                assertThat(response.get("code").asInt()).isIn(0, 112004);
                if (response.get("code").asInt() == 0) {
                    winners.add(response.get("data").get("inventoryMode").asString());
                }
            }

            // 成功的请求看到的都是同一个模式，也就是最终落库的那个
            String finalMode = (String) merchantRow(A).get("inventory_mode");
            assertThat(winners).isNotEmpty().containsOnly(finalMode);
            assertThat(merchantRow(A)).containsEntry("inventory_mode_locked", true);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void staleSnapshotReadsTheWinningSettingsWithoutOverwritingThem() {
        TransactionTemplate winner = new TransactionTemplate(tx.getTransactionManager());
        winner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        String count = "SELECT COUNT(*) FROM plat_merchant_setting WHERE merchant_id = ?";
        tx.executeWithoutResult(caller -> {
            assertThat(jdbc.sql(count).param(A).query(Integer.class).single()).isZero();
            winner.executeWithoutResult(status -> jdbc.sql("""
                    INSERT INTO plat_merchant_setting (merchant_id, unpaid_cancel_minutes, created_at, updated_at)
                    VALUES (?, 42, NOW(3), NOW(3))
                    """).param(A).update());
            assertThat(jdbc.sql(count).param(A).query(Integer.class).single()).isZero();
            assertThat(settingsOf(A).unpaidCancelMinutes()).isEqualTo(42);
        });
        assertThat(settingsOf(A).unpaidCancelMinutes()).isEqualTo(42);
    }

    @Test
    @Timeout(60)
    void concurrentSettingOfInsideTransactionsNeverReturnsNull() throws Exception {
        MerchantSettings expected = new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, false, InventoryMode.PER_STORE, false);
        int threads = 16;
        for (int round = 0; round < 3; round++) {
            jdbc.sql("DELETE FROM plat_merchant_setting WHERE merchant_id = ?").param(A).update();
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            try {
                List<Future<MerchantSettings>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await(10, TimeUnit.SECONDS);
                        // 在调用方事务里触发并发补建：current() 会先查 plat_merchant 建立 REPEATABLE READ 快照，再进 settingOf
                        return MerchantContext.callAs(A, () -> tx.execute(status -> settingApi.current()));
                    }));
                }
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                for (Future<MerchantSettings> future : futures) {
                    assertThat(future.get(30, TimeUnit.SECONDS)).isEqualTo(expected);
                }
            } finally {
                start.countDown();
                pool.shutdownNow();
                pool.awaitTermination(10, TimeUnit.SECONDS);
            }
            assertThat(jdbc.sql("SELECT COUNT(*) FROM plat_merchant_setting WHERE merchant_id = ?").param(A)
                    .query(Long.class).single()).isEqualTo(1L);
        }
    }

    @Test
    void atLeastOneFulfillmentMethodAndValuesInRange() throws Exception {
        String token = merchantToken(A);
        mvc.perform(jsonBody(put(SETTINGS), body(false, false, null, 15)).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(112005));
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, null, 0)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("unpaidCancelMinutes"));
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, null, 1441)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100001));
        mvc.perform(jsonBody(put(SETTINGS), body(true, true, "MIXED", 15)).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100002));
        mvc.perform(jsonBody(put(SETTINGS), "{\"expressEnabled\":true}").header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100001));
        assertThat(merchantRow(A)).containsEntry("express_enabled", false).containsEntry("inventory_mode_locked", false);
    }

    @Test
    void onlyOwnerAndAdminMayChangeSettings() throws Exception {
        for (String role : new String[] {"STORE_MANAGER", "CLERK"}) {
            mvc.perform(jsonBody(put(SETTINGS), body(true, true, "SHARED", 15)).header("Authorization", merchantToken(A, role)))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
            // 只读可以
            mvc.perform(get(SETTINGS).header("Authorization", merchantToken(A, role))).andExpect(jsonPath("$.code").value(0));
        }
        assertThat(merchantRow(A)).containsEntry("inventory_mode_locked", false).containsEntry("express_enabled", false);

        mvc.perform(jsonBody(put(SETTINGS), body(true, true, null, 15)).header("Authorization", merchantToken(A, "ADMIN")))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(SETTINGS)).andExpect(status().isUnauthorized());
        mvc.perform(get(SETTINGS).header("Authorization", platformToken())).andExpect(status().isUnauthorized());
    }
}
