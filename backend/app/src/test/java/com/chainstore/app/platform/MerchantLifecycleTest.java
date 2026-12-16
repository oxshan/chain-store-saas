package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** 商户列表 / 详情、停用、恢复、改套餐、套餐到期；以及这些状态对商户后台和 C 端的影响。到期不改状态，可用性实时计算。 */
class MerchantLifecycleTest extends PlatformTestSupport {

    private static final String MERCHANTS = "/api/platform/v1/merchants";

    @Autowired
    MerchantApi merchantApi;
    @Autowired
    ShopDirectory shops;

    private record Opened(long id, String shopCode, long planId) {
    }

    private Opened open(String shopName, String mode) throws Exception {
        long planId = createPlan(unique("生命周期版"), 3, 200);
        JsonNode approved = openMerchant(randomPhone(), shopName, mode, planId);
        return new Opened(Long.parseLong(approved.get("merchantId").asString()), approved.get("shopCode").asString(), planId);
    }

    /** 老板登录后拿到的商户后台 token（登录流程见 StaffLoginTest，这里直接签发）。 */
    private String ownerToken(long merchantId) {
        return ownerTokenOf(merchantId);
    }

    private void expectBackofficeUsable(String token) throws Exception {
        mvc.perform(get("/api/merchant/v1/settings").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
    }

    private void expectBackofficeRejected(String token) throws Exception {
        mvc.perform(get("/api/merchant/v1/settings").header("Authorization", token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
    }

    private void expectShopOpen(String shopCode) throws Exception {
        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/api/mall/v1/" + shopCode + "/demo/ping")).andExpect(jsonPath("$.code").value(0));
    }

    private void expectShopClosed(String shopCode) throws Exception {
        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(111001))
                .andExpect(jsonPath("$.msg").value("店铺暂停营业"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        // 店铺下的其他接口同样被拦住，不用各自判断
        mvc.perform(get("/api/mall/v1/" + shopCode + "/demo/ping")).andExpect(jsonPath("$.code").value(111001));
    }

    private List<String> auditActions(long merchantId) {
        return jdbc.sql("SELECT action FROM sys_audit_log WHERE target_type = 'MERCHANT' AND target_id = ? ORDER BY id")
                .param(merchantId).query(String.class).list();
    }

    @Test
    void suspendingClosesBackofficeAndShopAndResumingReopensThem() throws Exception {
        Opened m = open("橘子蛋糕", "SINGLE");
        String oldToken = ownerToken(m.id());
        expectBackofficeUsable(oldToken);
        expectShopOpen(m.shopCode());

        asPlatform(jsonBody(post(MERCHANTS + "/" + m.id() + "/suspend"), "{\"reason\":\"违规经营\"}"))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        expectBackofficeRejected(oldToken);
        // 停用期间新签发的 token 也不能用
        expectBackofficeRejected(ownerToken(m.id()));
        expectShopClosed(m.shopCode());
        assertThat(merchantApi.find(m.id())).get().extracting(MerchantInfo::available, MerchantInfo::status)
                .containsExactly(false, MerchantStatus.SUSPENDED);
        assertThatThrownBy(() -> merchantApi.requireOpenShop(m.shopCode()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.code()).isEqualTo(111001));
        // 重复停用：状态冲突
        asPlatform(post(MERCHANTS + "/" + m.id() + "/suspend")).andExpect(jsonPath("$.code").value(113006));

        asPlatform(post(MERCHANTS + "/" + m.id() + "/resume"))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.status").value("ACTIVE"));

        expectShopOpen(m.shopCode());
        // 停用前签发的 token 已全部失效，恢复后也要重新登录
        expectBackofficeRejected(oldToken);
        Thread.sleep(1100); // token 的签发时间精确到秒：等到下一秒再"重新登录"
        expectBackofficeUsable(ownerToken(m.id()));
        asPlatform(post(MERCHANTS + "/" + m.id() + "/resume")).andExpect(jsonPath("$.code").value(113006));

        assertThat(auditActions(m.id())).containsExactly("MERCHANT_SUSPEND", "MERCHANT_RESUME");
        assertThat(jdbc.sql("SELECT JSON_UNQUOTE(JSON_EXTRACT(detail, '$.reason')) FROM sys_audit_log "
                + "WHERE target_type = 'MERCHANT' AND target_id = ? AND action = 'MERCHANT_SUSPEND'")
                .param(m.id()).query(String.class).single()).isEqualTo("违规经营");
    }

    @Test
    void suspendingOneMerchantDoesNotAffectAnother() throws Exception {
        Opened a = open("停用的店", "SINGLE");
        Opened b = open("正常的店", "SINGLE");
        String bToken = ownerToken(b.id());

        asPlatform(post(MERCHANTS + "/" + a.id() + "/suspend")).andExpect(jsonPath("$.code").value(0));

        expectBackofficeUsable(bToken);
        expectShopOpen(b.shopCode());
        expectShopClosed(a.shopCode());
    }

    @Test
    void expiredPlanClosesTheShopButNotTheBackofficeAndRenewalReopensItAtOnce() throws Exception {
        Opened m = open("到期的店", "SINGLE");
        String token = ownerToken(m.id());
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) - INTERVAL 1 SECOND WHERE id = ?").param(m.id()).update();

        // C 端暂停营业
        expectShopClosed(m.shopCode());
        // 商户后台仍可登录查看，设置接口告诉前端要提示续期
        mvc.perform(get("/api/merchant/v1/settings").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.planExpired").value(true))
                .andExpect(jsonPath("$.data.planExpireAt").value(org.hamcrest.Matchers.endsWith("+08:00")))
                .andExpect(jsonPath("$.data.planName").value(org.hamcrest.Matchers.startsWith("生命周期版")));
        // 到期不改状态、不记审计：平台看到的是「正常 + 已到期」
        asPlatform(get(MERCHANTS + "/" + m.id()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.planExpired").value(true))
                .andExpect(jsonPath("$.data.auditLogs[0].action").value("APPLICATION_APPROVE"));
        assertThat(merchantApi.find(m.id())).get().extracting(MerchantInfo::available, MerchantInfo::status)
                .containsExactly(false, MerchantStatus.ACTIVE);
        assertThat(auditActions(m.id())).isEmpty();

        // 续期后立即恢复，不需要平台再点「恢复」；到期前签发的 token 也继续有效
        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"),
                "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(m.planId(), oneYearLater())))
                .andExpect(jsonPath("$.data.planExpired").value(false)).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        expectShopOpen(m.shopCode());
        mvc.perform(get("/api/merchant/v1/settings").header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.planExpired").value(false));
        assertThat(auditActions(m.id())).containsExactly("MERCHANT_CHANGE_PLAN");
    }

    @Test
    void adminSuspensionAndPlanExpiryAreIndependent() throws Exception {
        Opened m = open("又停用又到期的店", "SINGLE");
        String token = ownerToken(m.id());
        asPlatform(post(MERCHANTS + "/" + m.id() + "/suspend")).andExpect(jsonPath("$.code").value(0));
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) - INTERVAL 1 SECOND WHERE id = ?").param(m.id()).update();

        // 管理员停用：后台和 C 端都不可用
        expectBackofficeRejected(token);
        expectShopClosed(m.shopCode());

        // 续期不会解除管理员的停用
        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"),
                "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(m.planId(), oneYearLater())))
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        expectShopClosed(m.shopCode());

        // 恢复不看套餐是否到期：再次到期的商户恢复后，后台能进、C 端仍暂停营业
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) - INTERVAL 1 SECOND WHERE id = ?").param(m.id()).update();
        asPlatform(post(MERCHANTS + "/" + m.id() + "/resume"))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        Thread.sleep(1100); // 停用前签发的 token 已失效，等到下一秒再"重新登录"
        expectBackofficeUsable(ownerToken(m.id()));
        expectShopClosed(m.shopCode());
    }

    @Test
    void shopDirectoryReportsSuspendedAndExpiredShopsAsInactive() throws Exception {
        Opened m = open("目录里的店", "SINGLE");

        assertThat(shops.findByShopCode(m.shopCode())).contains(new ShopRef(m.id(), m.shopCode(), "目录里的店", true));
        // 不存在、格式不对的 shopCode：查不到（也不会把怪字符带进查询）
        assertThat(shops.findByShopCode("no-such-shop")).isEmpty();
        assertThat(shops.findByShopCode("a'; DROP TABLE plat_merchant; --")).isEmpty();
        assertThat(shops.findByShopCode("x".repeat(33))).isEmpty();
        assertThat(shops.findByShopCode("")).isEmpty();
        assertThat(shops.findByShopCode(null)).isEmpty();
        mvc.perform(get("/api/mall/v1/" + "x".repeat(33) + "/shop")).andExpect(jsonPath("$.code").value(113001));

        // 套餐到期：状态还是 ACTIVE，但店铺已不可用
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) - INTERVAL 1 SECOND WHERE id = ?").param(m.id()).update();
        assertThat(shops.findByShopCode(m.shopCode())).get().extracting(ShopRef::active).isEqualTo(false);

        // 续期后恢复可用；停用后又不可用
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) + INTERVAL 1 DAY WHERE id = ?").param(m.id()).update();
        assertThat(shops.findByShopCode(m.shopCode())).get().extracting(ShopRef::active).isEqualTo(true);
        asPlatform(post(MERCHANTS + "/" + m.id() + "/suspend")).andExpect(jsonPath("$.code").value(0));
        assertThat(shops.findByShopCode(m.shopCode())).contains(new ShopRef(m.id(), m.shopCode(), "目录里的店", false));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 37})
    void changingPlanUpdatesLimitsAndIsAudited(int second) throws Exception {
        ensureAdmin();
        Opened m = open("麦田手作吐司", "CHAIN");
        String smallName = unique("连锁入门版");
        long small = createPlan(smallName, 1, 20);
        assertThat(merchantApi.planLimits(m.id())).isEqualTo(new PlanLimits(3, 200));
        String expireAt = oneYearLater(second);

        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"), "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(small, expireAt)))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.planId").value(Long.toString(small)))
                .andExpect(jsonPath("$.data.planName").value(smallName))
                .andExpect(jsonPath("$.data.maxStores").value(1))
                .andExpect(jsonPath("$.data.maxProducts").value(20))
                .andExpect(jsonPath("$.data.planExpireAt").value(expireAt))
                .andExpect(jsonPath("$.data.usage.locationCount").value(0))
                // 商品模块（F5）已提供商品数用量：只统计总部商品
                .andExpect(jsonPath("$.data.usage.productCount").value(0))
                // 操作记录：最新的在前，含入驻审核那一条
                .andExpect(jsonPath("$.data.auditLogs[0].action").value("MERCHANT_CHANGE_PLAN"))
                .andExpect(jsonPath("$.data.auditLogs[0].actorName").value("测试管理员"))
                .andExpect(jsonPath("$.data.auditLogs[1].action").value("APPLICATION_APPROVE"));
        assertThat(merchantApi.planLimits(m.id())).isEqualTo(new PlanLimits(1, 20));
        JsonNode detail = json.readTree(jdbc.sql("SELECT detail FROM sys_audit_log WHERE target_type = 'MERCHANT' AND target_id = ?")
                .param(m.id()).query(String.class).single());
        assertThat(detail.get("fromPlanId").asString()).isEqualTo(Long.toString(m.planId()));
        assertThat(detail.get("toPlanId").asString()).isEqualTo(Long.toString(small));
        assertThat(detail.get("toMaxStores").asInt()).isEqualTo(1);

        // 不合法的改套餐：过去的有效期、不存在或已停用的套餐；都不改数据
        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"), "{\"planId\":\"%d\",\"planExpireAt\":\"2020-01-01T00:00:00+08:00\"}".formatted(small)))
                .andExpect(jsonPath("$.code").value(112003));
        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"), "{\"planId\":\"987654321\",\"planExpireAt\":\"%s\"}".formatted(expireAt)))
                .andExpect(jsonPath("$.code").value(113004));
        asPlatform(jsonBody(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/api/platform/v1/plans/" + m.planId() + "/status"), "{\"status\":\"DISABLED\"}"));
        asPlatform(jsonBody(put(MERCHANTS + "/" + m.id() + "/plan"), "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(m.planId(), expireAt)))
                .andExpect(jsonPath("$.code").value(112002));
        assertThat(merchantApi.planLimits(m.id())).isEqualTo(new PlanLimits(1, 20));
        assertThat(auditActions(m.id())).containsExactly("MERCHANT_CHANGE_PLAN");

        // 商品用量随总部商品数变化
        String owner = merchantToken(m.id());
        String category = json.readTree(mvc.perform(post("/api/merchant/v1/categories").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"吐司\"}"))
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asString();
        mvc.perform(post("/api/merchant/v1/hq-products").header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId":"%s","title":"原味吐司","fulfillmentType":"PICKUP_ONLY","presaleLeadMinutes":0,
                                 "sevenDayReturn":false,"skus":[{"price":1800}]}""".formatted(category)))
                .andExpect(jsonPath("$.code").value(0));
        asPlatform(get(MERCHANTS + "/" + m.id())).andExpect(jsonPath("$.data.usage.productCount").value(1));
    }

    @Test
    void listFiltersByStatusNameAndPlanAndDetailShowsUsage() throws Exception {
        String shopName = unique("巷口小甜饼");
        Opened m = open(shopName, "SINGLE");
        Opened other = open(unique("别家店"), "SINGLE");

        asPlatform(get(MERCHANTS).param("keyword", shopName))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(m.id())))
                .andExpect(jsonPath("$.data.list[0].shopCode").value(m.shopCode()))
                .andExpect(jsonPath("$.data.list[0].businessMode").value("SINGLE"))
                .andExpect(jsonPath("$.data.list[0].inventoryMode").value("PER_STORE"))
                .andExpect(jsonPath("$.data.list[0].planExpired").value(false))
                .andExpect(jsonPath("$.data.list[0].status").value("ACTIVE"));
        asPlatform(get(MERCHANTS).param("keyword", m.shopCode())).andExpect(jsonPath("$.data.total").value(1));
        asPlatform(get(MERCHANTS).param("planId", Long.toString(m.planId())))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(m.id())));
        asPlatform(post(MERCHANTS + "/" + m.id() + "/suspend"));
        asPlatform(get(MERCHANTS).param("status", "SUSPENDED").param("keyword", shopName)).andExpect(jsonPath("$.data.total").value(1));
        asPlatform(get(MERCHANTS).param("status", "ACTIVE").param("keyword", shopName)).andExpect(jsonPath("$.data.total").value(0));

        // 单店商户开通时建了一个默认门店；统计只算本商户的
        asPlatform(get(MERCHANTS + "/" + m.id()))
                .andExpect(jsonPath("$.data.usage.locationCount").value(1))
                .andExpect(jsonPath("$.data.maxStores").value(3))
                .andExpect(jsonPath("$.data.wxSubMchid").value("MOCK-" + m.shopCode()))
                .andExpect(jsonPath("$.data.inventoryModeLocked").value(true));
        asPlatform(get(MERCHANTS + "/" + other.id())).andExpect(jsonPath("$.data.usage.locationCount").value(1));
    }

    @Test
    void unknownMerchantAndUnknownShopAreNotFound() throws Exception {
        asPlatform(get(MERCHANTS + "/987654321")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(113003));
        asPlatform(post(MERCHANTS + "/987654321/suspend")).andExpect(jsonPath("$.code").value(113003));
        asPlatform(post(MERCHANTS + "/987654321/resume")).andExpect(jsonPath("$.code").value(113003));
        asPlatform(jsonBody(put(MERCHANTS + "/987654321/plan"), "{\"planId\":\"1\",\"planExpireAt\":\"%s\"}".formatted(oneYearLater())))
                .andExpect(jsonPath("$.code").value(113003));
        mvc.perform(get("/api/mall/v1/no-such-shop/shop")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(113001));
        // token 里的商户不存在：按登录失效处理
        mvc.perform(get("/api/merchant/v1/settings")
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.merchant(1L, 987654321L, "OWNER"))))
                .andExpect(status().isUnauthorized());
        // 商户 token 不能调平台接口
        mvc.perform(post(MERCHANTS + "/1/suspend").header("Authorization", merchantToken(7301L))).andExpect(status().isUnauthorized());
    }
}
