package com.chainstore.app.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.marketing.api.MarketingErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 商户后台优惠券模板与满减活动：CRUD、规则校验、满减互斥、店长 403、商户隔离（F9）。 */
class MerchantMarketingAdminTest extends IntegrationTest {

    private static final long A = 9101L;
    private static final long B = 9102L;
    private static final String COUPONS = "/api/merchant/v1/coupons";
    private static final String FULL_REDUCTIONS = "/api/merchant/v1/full-reductions";

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    String ownerA;
    String adminA;
    String managerA;
    String ownerB;
    long storeA1;
    long storeA2;

    @BeforeEach
    void seed() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM mkt_member_coupon WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_template WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM store_location WHERE merchant_id IN (?, ?)").params(A, B).update();

        storeA1 = insertStore(A, 910101L, "A1");
        storeA2 = insertStore(A, 910102L, "A2");

        ownerA = merchantToken(A, "OWNER");
        adminA = merchantToken(A, "ADMIN");
        managerA = merchantToken(A, "STORE_MANAGER");
        ownerB = merchantToken(B, "OWNER");
    }

    private long insertStore(long merchantId, long id, String code) {
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, "门店-" + code, code).update();
        return id;
    }

    private String createCouponAndGetId(String token, String body) throws Exception {
        String resp = mvc.perform(post(COUPONS).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(resp);
        return root.path("data").path("id").asString();
    }

    private String createFullReductionAndGetId(String token, String body) throws Exception {
        String resp = mvc.perform(post(FULL_REDUCTIONS).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(resp);
        return root.path("data").path("id").asString();
    }

    @Test
    void couponCrudValidationRuleLockAndStop() throws Exception {
        // 新建满减券（指定门店 + 指定商品 + 固定有效期）
        String createBody = """
                {
                  "name": "周年满100减20",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 10000,
                  "discountAmount": 2000,
                  "storeScope": "SPECIFIED",
                  "storeIds": ["%d"],
                  "productScope": "SPECIFIED",
                  "productIds": ["1001", "1002"],
                  "validType": "FIXED",
                  "validStart": "2026-12-01T00:00:00+08:00",
                  "validEnd": "2026-12-31T23:59:59+08:00",
                  "totalQty": 100,
                  "perCustomerLimit": 2
                }
                """.formatted(storeA1);
        String id = createCouponAndGetId(ownerA, createBody);

        // 详情返回范围 ID
        mvc.perform(get(COUPONS + "/" + id).header("Authorization", adminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("周年满100减20"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.storeIds[0]").value(Long.toString(storeA1)))
                .andExpect(jsonPath("$.data.productIds.length()").value(2));

        // 列表分页筛选
        mvc.perform(get(COUPONS).header("Authorization", ownerA)
                        .param("type", "AMOUNT_OFF").param("keyword", "周年"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(id));

        // 未发放时允许修改规则（含面额与门槛）
        String updateBeforeIssue = """
                {
                  "name": "周年满100减25",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 10000,
                  "discountAmount": 2500,
                  "storeScope": "SPECIFIED",
                  "storeIds": ["%d"],
                  "productScope": "ALL",
                  "validType": "FIXED",
                  "validStart": "2026-12-01T00:00:00+08:00",
                  "validEnd": "2026-12-31T23:59:59+08:00",
                  "totalQty": 150,
                  "perCustomerLimit": 3
                }
                """.formatted(storeA1);
        mvc.perform(put(COUPONS + "/" + id).header("Authorization", adminA)
                        .contentType(MediaType.APPLICATION_JSON).content(updateBeforeIssue))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.discountAmount").value(2500))
                .andExpect(jsonPath("$.data.productScope").value("ALL"));

        // 模拟已发放 10 张：改面额被拒绝、totalQty < issuedQty 被拒绝、只增发与改名允许
        jdbc.sql("UPDATE mkt_coupon_template SET issued_qty = 10 WHERE id = ?").param(Long.parseLong(id)).update();

        String badRuleEdit = updateBeforeIssue.replace("2500", "3000");
        mvc.perform(put(COUPONS + "/" + id).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(badRuleEdit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_RULE_LOCKED.code()));

        String badQtyEdit = updateBeforeIssue.replace("150", "5");
        mvc.perform(put(COUPONS + "/" + id).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(badQtyEdit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_TOTAL_QTY_TOO_SMALL.code()));

        String okQtyEdit = updateBeforeIssue.replace("周年满100减25", "周年加量券").replace("150", "200");
        mvc.perform(put(COUPONS + "/" + id).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(okQtyEdit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.name").value("周年加量券"))
                .andExpect(jsonPath("$.data.totalQty").value(200));

        // 停用
        mvc.perform(post(COUPONS + "/" + id + "/stop").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("STOPPED"));

        // 校验非法参数：不存在的门店 ID
        String badStore = createBody.replace(Long.toString(storeA1), "999999");
        mvc.perform(post(COUPONS).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(badStore))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.SCOPE_TARGET_NOT_FOUND.code()));
    }

    @Test
    void fullReductionConflictDetectionAndNonOverlappingAllowed() throws Exception {
        // 活动 1：门店 A1，商品 1001，12/01 - 12/15
        String act1 = """
                {
                  "name": "冬季满减1",
                  "tiers": [
                    {"thresholdAmount": 20000, "reduceAmount": 2000},
                    {"thresholdAmount": 10000, "reduceAmount": 800}
                  ],
                  "storeScope": "SPECIFIED",
                  "storeIds": ["%d"],
                  "productScope": "SPECIFIED",
                  "productIds": ["1001"],
                  "startAt": "2026-12-01T00:00:00+08:00",
                  "endAt": "2026-12-15T00:00:00+08:00"
                }
                """.formatted(storeA1);
        String id1 = createFullReductionAndGetId(ownerA, act1);

        // 阶梯按门槛升序保存
        mvc.perform(get(FULL_REDUCTIONS + "/" + id1).header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tiers[0].thresholdAmount").value(10000))
                .andExpect(jsonPath("$.data.tiers[1].thresholdAmount").value(20000));

        // 活动 2：全门店 + 商品 1001 + 重叠时间 → 冲突 202006
        String conflictAct = """
                {
                  "name": "冲突满减",
                  "tiers": [{"thresholdAmount": 10000, "reduceAmount": 1000}],
                  "storeScope": "ALL",
                  "productScope": "SPECIFIED",
                  "productIds": ["1001", "1002"],
                  "startAt": "2026-12-10T00:00:00+08:00",
                  "endAt": "2026-12-20T00:00:00+08:00"
                }
                """;
        mvc.perform(post(FULL_REDUCTIONS).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(conflictAct))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.FULL_REDUCTION_CONFLICT.code()));

        // 活动 3：不同门店 A2 + 商品 1001 + 重叠时间 → 允许
        String diffStoreAct = act1.replace("冬季满减1", "A2门店满减").replace(Long.toString(storeA1), Long.toString(storeA2));
        createFullReductionAndGetId(ownerA, diffStoreAct);

        // 活动 4：门店 A1 + 不同商品 1002 + 重叠时间 → 允许
        String diffProductAct = act1.replace("冬季满减1", "商品1002满减").replace("1001", "1002");
        createFullReductionAndGetId(ownerA, diffProductAct);

        // 停用活动 1 后，原先与活动 1 冲突（门店 A1 + 商品 1001）的活动可以新建
        mvc.perform(post(FULL_REDUCTIONS + "/" + id1 + "/stop").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("STOPPED"));

        String nonConflictAfterStop = act1.replace("冬季满减1", "停用后重建满减");
        String idAfterStop = createFullReductionAndGetId(ownerA, nonConflictAfterStop);
        assertThat(idAfterStop).isNotBlank();

        // 非法阶梯：减额 >= 门槛
        String badTier = """
                {
                  "name": "非法阶梯",
                  "tiers": [{"thresholdAmount": 1000, "reduceAmount": 1000}],
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "startAt": "2027-01-01T00:00:00+08:00",
                  "endAt": "2027-01-10T00:00:00+08:00"
                }
                """;
        mvc.perform(post(FULL_REDUCTIONS).header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(badTier))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID.code()));
    }

    @Test
    void storeManagerIsReadOnlyAndGets403OnWriteEndpoints() throws Exception {
        String couponBody = """
                {
                  "name": "全场9折",
                  "type": "DISCOUNT",
                  "thresholdAmount": 0,
                  "discountRate": 90,
                  "maxDiscountAmount": 5000,
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "validType": "RELATIVE",
                  "validDays": 7,
                  "totalQty": 50,
                  "perCustomerLimit": 1
                }
                """;
        String couponId = createCouponAndGetId(ownerA, couponBody);

        String frBody = """
                {
                  "name": "全场满减",
                  "tiers": [{"thresholdAmount": 10000, "reduceAmount": 1000}],
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "startAt": "2026-12-01T00:00:00+08:00",
                  "endAt": "2026-12-31T00:00:00+08:00"
                }
                """;
        String frId = createFullReductionAndGetId(ownerA, frBody);

        // 店长可读
        mvc.perform(get(COUPONS).header("Authorization", managerA)).andExpect(status().isOk());
        mvc.perform(get(COUPONS + "/" + couponId).header("Authorization", managerA)).andExpect(status().isOk());
        mvc.perform(get(FULL_REDUCTIONS).header("Authorization", managerA)).andExpect(status().isOk());
        mvc.perform(get(FULL_REDUCTIONS + "/" + frId).header("Authorization", managerA)).andExpect(status().isOk());

        // 店长写操作全部 403
        mvc.perform(post(COUPONS).header("Authorization", managerA)
                        .contentType(MediaType.APPLICATION_JSON).content(couponBody))
                .andExpect(status().isForbidden());
        mvc.perform(put(COUPONS + "/" + couponId).header("Authorization", managerA)
                        .contentType(MediaType.APPLICATION_JSON).content(couponBody))
                .andExpect(status().isForbidden());
        mvc.perform(post(COUPONS + "/" + couponId + "/stop").header("Authorization", managerA))
                .andExpect(status().isForbidden());

        mvc.perform(post(FULL_REDUCTIONS).header("Authorization", managerA)
                        .contentType(MediaType.APPLICATION_JSON).content(frBody))
                .andExpect(status().isForbidden());
        mvc.perform(put(FULL_REDUCTIONS + "/" + frId).header("Authorization", managerA)
                        .contentType(MediaType.APPLICATION_JSON).content(frBody))
                .andExpect(status().isForbidden());
        mvc.perform(post(FULL_REDUCTIONS + "/" + frId + "/stop").header("Authorization", managerA))
                .andExpect(status().isForbidden());
    }

    @Test
    void merchantIsolationPreventsCrossTenantReadUpdateStop() throws Exception {
        String couponBody = """
                {
                  "name": "商户A专属券",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 5000,
                  "discountAmount": 500,
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "validType": "RELATIVE",
                  "validDays": 7,
                  "totalQty": 100,
                  "perCustomerLimit": 2
                }
                """;
        String couponIdA = createCouponAndGetId(ownerA, couponBody);

        String frBody = """
                {
                  "name": "商户A满减",
                  "tiers": [{"thresholdAmount": 10000, "reduceAmount": 1000}],
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "startAt": "2026-12-01T00:00:00+08:00",
                  "endAt": "2026-12-31T00:00:00+08:00"
                }
                """;
        String frIdA = createFullReductionAndGetId(ownerA, frBody);

        // 商户 B 列表看不到 A 的数据
        mvc.perform(get(COUPONS).header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(FULL_REDUCTIONS).header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        // 商户 B 按 ID 访问/修改/停用 A 的资源一律报不存在（不泄露存在性）
        mvc.perform(get(COUPONS + "/" + couponIdA).header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND.code()));
        mvc.perform(put(COUPONS + "/" + couponIdA).header("Authorization", ownerB)
                        .contentType(MediaType.APPLICATION_JSON).content(couponBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND.code()));
        mvc.perform(post(COUPONS + "/" + couponIdA + "/stop").header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND.code()));

        mvc.perform(get(FULL_REDUCTIONS + "/" + frIdA).header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.FULL_REDUCTION_NOT_FOUND.code()));
        mvc.perform(post(FULL_REDUCTIONS + "/" + frIdA + "/stop").header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.FULL_REDUCTION_NOT_FOUND.code()));

        // 商户 B 可以建完全相同时间与全店范围的满减活动，互不冲突
        createFullReductionAndGetId(ownerB, frBody);
    }
}
