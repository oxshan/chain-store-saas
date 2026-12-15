package com.chainstore.app.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.common.error.BizException;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.service.MallMarketingService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/** C 端领券中心、领券（含高并发防超发/防超领）、我的优惠券分页、生效满减摘要与商户隔离（F9）。 */
class MallMarketingTest extends CustomerTestSupport {

    private static final long A = 9201L;
    private static final long B = 9202L;

    @Autowired
    MallMarketingService mallMarketingService;

    String shopA;
    String shopB;
    String ownerA;
    String ownerB;

    @BeforeEach
    void seed() {
        jdbc.sql("DELETE FROM mkt_member_coupon WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_template WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();

        shopA = createShop(A, "ACTIVE");
        shopB = createShop(B, "ACTIVE");
        ownerA = merchantToken(A, "OWNER");
        ownerB = merchantToken(B, "OWNER");
    }

    private long createTemplate(String token, String body) throws Exception {
        String resp = mvc.perform(post("/api/merchant/v1/coupons").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.readTree(resp).path("data").path("id").asString());
    }

    @Test
    void claimFlowRelativeValidityTabsAndMerchantIsolation() throws Exception {
        long relativeTplId = createTemplate(ownerA, """
                {
                  "name": "新人满50减10",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 5000,
                  "discountAmount": 1000,
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "validType": "RELATIVE",
                  "validDays": 7,
                  "totalQty": 10,
                  "perCustomerLimit": 1
                }
                """);

        // 匿名访问领券中心
        mvc.perform(get(mall(shopA, "/coupons")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(Long.toString(relativeTplId)))
                .andExpect(jsonPath("$.data[0].claimedCount").value(0))
                .andExpect(jsonPath("$.data[0].claimable").value(true));

        // 商户 B 领券中心看不到 A 的券
        mvc.perform(get(mall(shopB, "/coupons")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 顾客登录并领券（使用 Idempotency-Key 验证幂等）
        Session customer = login(shopA, newPhone());
        String idemKey = UUID.randomUUID().toString();
        LocalDateTime claimTime = LocalDateTime.now(clock);

        String claimResp1 = mvc.perform(post(mall(shopA, "/coupons/" + relativeTplId + "/claim"))
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", idemKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("UNUSED"))
                .andReturn().getResponse().getContentAsString();
        String couponId = json.readTree(claimResp1).path("data").path("id").asString();

        // 校验 RELATIVE 有效期精确为 [validStart, validStart.plusDays(7)]
        LocalDateTime storedStart = jdbc.sql("SELECT valid_start FROM mkt_member_coupon WHERE id = ?")
                .param(Long.parseLong(couponId)).query(LocalDateTime.class).single();
        LocalDateTime storedEnd = jdbc.sql("SELECT valid_end FROM mkt_member_coupon WHERE id = ?")
                .param(Long.parseLong(couponId)).query(LocalDateTime.class).single();
        assertThat(Duration.between(claimTime, storedStart).abs()).isLessThan(Duration.ofSeconds(5));
        assertThat(storedEnd).isEqualTo(storedStart.plusDays(7));

        // 同一 Idempotency-Key 重放返回同一张券，不扣库存
        mvc.perform(post(mall(shopA, "/coupons/" + relativeTplId + "/claim"))
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", idemKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(couponId));

        // 换 Idempotency-Key 再领超出每人限领 1 张
        mvc.perform(post(mall(shopA, "/coupons/" + relativeTplId + "/claim"))
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_LIMIT_EXCEEDED.code()));

        // 在商户 B 尝试领 A 的券 → 模板不存在（商户隔离）
        mvc.perform(post(mall(shopB, "/coupons/" + relativeTplId + "/claim"))
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND.code()));

        // 登录态领券中心显示已领 1、不可再领
        mvc.perform(get(mall(shopA, "/coupons")).header("Authorization", customer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].claimedCount").value(1))
                .andExpect(jsonPath("$.data[0].claimable").value(false));

        // 我的优惠券 UNUSED tab 有 1 张，EXPIRED tab 有 0 张
        mvc.perform(get(mall(shopA, "/me/coupons")).header("Authorization", customer.bearer())
                        .param("status", "UNUSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(couponId));
        mvc.perform(get(mall(shopA, "/me/coupons")).header("Authorization", customer.bearer())
                        .param("status", "EXPIRED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list.length()").value(0));

        // 推进时钟超过 7 天：UNUSED 自动归入 EXPIRED tab 展示
        clock.advance(Duration.ofDays(8));
        mvc.perform(get(mall(shopA, "/me/coupons")).header("Authorization", customer.bearer())
                        .param("status", "UNUSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list.length()").value(0));
        mvc.perform(get(mall(shopA, "/me/coupons")).header("Authorization", customer.bearer())
                        .param("status", "EXPIRED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].status").value("EXPIRED"));
    }

    @Test
    @Timeout(60)
    void concurrentClaimsNeverOversellTotalQty() throws Exception {
        long tplId = createTemplate(ownerA, """
                {
                  "name": "限量5张秒杀券",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 0,
                  "discountAmount": 500,
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "validType": "RELATIVE",
                  "validDays": 3,
                  "totalQty": 5,
                  "perCustomerLimit": 1
                }
                """);

        int threads = 12;
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger outOfStock = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long customerId = 92_100_000L + i;
                Callable<Void> task = () -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        mallMarketingService.claimCoupon(shopA, customerId, tplId);
                        succeeded.incrementAndGet();
                    } catch (BizException ex) {
                        if (ex.errorCode() == MarketingErrorCode.COUPON_OUT_OF_STOCK) {
                            outOfStock.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                };
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Void> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        assertThat(succeeded.get()).isEqualTo(5);
        assertThat(outOfStock.get()).isEqualTo(7);
        int issuedQty = jdbc.sql("SELECT issued_qty FROM mkt_coupon_template WHERE id = ?")
                .param(tplId).query(Integer.class).single();
        long couponRows = jdbc.sql("SELECT COUNT(*) FROM mkt_member_coupon WHERE template_id = ?")
                .param(tplId).query(Long.class).single();
        assertThat(issuedQty).isEqualTo(5);
        assertThat(couponRows).isEqualTo(5);
    }

    @Test
    @Timeout(60)
    void concurrentClaimsBySameCustomerNeverExceedPerCustomerLimit() throws Exception {
        long tplId = createTemplate(ownerA, """
                {
                  "name": "每人限领2张",
                  "type": "AMOUNT_OFF",
                  "thresholdAmount": 0,
                  "discountAmount": 500,
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "validType": "RELATIVE",
                  "validDays": 3,
                  "totalQty": 20,
                  "perCustomerLimit": 2
                }
                """);

        long sameCustomer = 92_200_001L;
        int threads = 8;
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger limitExceeded = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Void> task = () -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        mallMarketingService.claimCoupon(shopA, sameCustomer, tplId);
                        succeeded.incrementAndGet();
                    } catch (BizException ex) {
                        if (ex.errorCode() == MarketingErrorCode.COUPON_LIMIT_EXCEEDED) {
                            limitExceeded.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                };
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Void> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(limitExceeded.get()).isEqualTo(6);
        int issuedQty = jdbc.sql("SELECT issued_qty FROM mkt_coupon_template WHERE id = ?")
                .param(tplId).query(Integer.class).single();
        long couponRows = jdbc.sql("SELECT COUNT(*) FROM mkt_member_coupon WHERE template_id = ? AND customer_id = ?")
                .params(tplId, sameCustomer).query(Long.class).single();
        assertThat(issuedQty).isEqualTo(2);
        assertThat(couponRows).isEqualTo(2);
    }

    @Test
    void activeFullReductionsPublicEndpointAndStoreFilter() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock);
        String frBody = """
                {
                  "name": "全店满200减30",
                  "tiers": [{"thresholdAmount": 20000, "reduceAmount": 3000}],
                  "storeScope": "ALL",
                  "productScope": "ALL",
                  "startAt": "%s+08:00",
                  "endAt": "%s+08:00"
                }
                """.formatted(now.minusHours(1), now.plusDays(2));
        mvc.perform(post("/api/merchant/v1/full-reductions").header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(frBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get(mall(shopA, "/full-reductions/active")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("全店满200减30"));

        mvc.perform(get(mall(shopB, "/full-reductions/active")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }
}
