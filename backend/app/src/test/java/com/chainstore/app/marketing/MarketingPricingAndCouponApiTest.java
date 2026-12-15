package com.chainstore.app.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.LineDiscountDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import com.chainstore.marketing.dto.CouponTemplateRspDTO;
import com.chainstore.marketing.dto.CouponTemplateSaveReqDTO;
import com.chainstore.marketing.dto.FullReductionSaveReqDTO;
import com.chainstore.marketing.dto.FullReductionTierDTO;
import com.chainstore.marketing.dto.MallMemberCouponRspDTO;
import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.enums.ValidType;
import com.chainstore.marketing.service.CouponTemplateService;
import com.chainstore.marketing.service.FullReductionService;
import com.chainstore.marketing.service.MallMarketingService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.transaction.support.TransactionTemplate;

/** MarketingPricingApi 试算分摊与 MemberCouponApi 锁/核销/释放/返还幂等、并发与商户隔离（F9）。 */
class MarketingPricingAndCouponApiTest extends CustomerTestSupport {

    private static final long A = 9301L;
    private static final long B = 9302L;
    private static final long CUSTOMER = 93_000_001L;
    private static final long STORE_A1 = 930101L;
    private static final long STORE_A2 = 930102L;

    @Autowired
    MarketingPricingApi pricingApi;
    @Autowired
    MemberCouponApi memberCouponApi;
    @Autowired
    CouponTemplateService couponTemplateService;
    @Autowired
    FullReductionService fullReductionService;
    @Autowired
    MallMarketingService mallMarketingService;
    @Autowired
    TransactionTemplate tx;

    String shopA;

    @BeforeEach
    void seed() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM mkt_member_coupon WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_coupon_template WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction_scope_relation WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mkt_full_reduction WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM store_location WHERE merchant_id IN (?, ?)").params(A, B).update();

        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '门店1', 'S1', 1, 'ACTIVE', NOW(3), NOW(3)),
                       (?, ?, 'STORE', 0, '门店2', 'S2', 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(STORE_A1, A, STORE_A2, A).update();

        shopA = jdbc.sql("SELECT shop_code FROM plat_merchant WHERE id = ?").param(A).query(String.class).single();
    }

    @Test
    void fullReductionAndCouponPricingWithProportionalAllocation() {
        LocalDateTime now = LocalDateTime.now(clock);

        // 满减活动：仅限门店 A1，全商品，满 10000 减 1000、满 20000 减 3000
        MerchantContext.runAs(A, () -> {
            FullReductionSaveReqDTO fr = new FullReductionSaveReqDTO();
            fr.setName("双档满减");
            fr.setTiers(List.of(
                    new FullReductionTierDTO(10000L, 1000L),
                    new FullReductionTierDTO(20000L, 3000L)));
            fr.setStoreScope(ScopeType.SPECIFIED);
            fr.setStoreIds(List.of(STORE_A1));
            fr.setProductScope(ScopeType.ALL);
            fr.setStartAt(now.minusHours(1));
            fr.setEndAt(now.plusDays(1));
            fullReductionService.create(fr);
        });

        // 3 个商品各 10000 分，总计 30000 分，命中满 20000 减 3000；每行均分 1000 分
        List<PricingItemDTO> items = List.of(
                new PricingItemDTO(101L, 1011L, 10000L),
                new PricingItemDTO(102L, 1021L, 10000L),
                new PricingItemDTO(103L, 1031L, 10000L));

        FullReductionQuoteDTO frQuote = MerchantContext.callAs(A, () -> pricingApi.quoteFullReduction(STORE_A1, items));
        assertThat(frQuote.getTotalDiscountAmount()).isEqualTo(3000L);
        assertThat(frQuote.getHits()).hasSize(1);
        assertThat(frQuote.getHits().getFirst().getThresholdAmount()).isEqualTo(20000L);
        assertThat(frQuote.getItemDiscounts()).extracting(LineDiscountDTO::getDiscountAmount)
                .containsExactly(1000L, 1000L, 1000L);

        // 门店 A2 不适用该满减活动
        FullReductionQuoteDTO frQuoteOtherStore = MerchantContext.callAs(A,
                () -> pricingApi.quoteFullReduction(STORE_A2, items));
        assertThat(frQuoteOtherStore.getTotalDiscountAmount()).isZero();

        // 建 2 张券：一张 85 折封顶 2000（适用商品 101/102），一张满 30000 减 5000（满减后 27000 不满足门槛）
        CouponTemplateRspDTO discountTpl = MerchantContext.callAs(A, () -> {
            CouponTemplateSaveReqDTO req = new CouponTemplateSaveReqDTO();
            req.setName("85折封顶20元");
            req.setType(CouponType.DISCOUNT);
            req.setThresholdAmount(10000L);
            req.setDiscountRate(85);
            req.setMaxDiscountAmount(2000L);
            req.setStoreScope(ScopeType.ALL);
            req.setProductScope(ScopeType.SPECIFIED);
            req.setProductIds(List.of(101L, 102L));
            req.setValidType(ValidType.RELATIVE);
            req.setValidDays(7);
            req.setTotalQty(10);
            req.setPerCustomerLimit(1);
            return couponTemplateService.create(req);
        });
        CouponTemplateRspDTO highThresholdTpl = MerchantContext.callAs(A, () -> {
            CouponTemplateSaveReqDTO req = new CouponTemplateSaveReqDTO();
            req.setName("满300减50");
            req.setType(CouponType.AMOUNT_OFF);
            req.setThresholdAmount(30000L);
            req.setDiscountAmount(5000L);
            req.setStoreScope(ScopeType.ALL);
            req.setProductScope(ScopeType.ALL);
            req.setValidType(ValidType.RELATIVE);
            req.setValidDays(7);
            req.setTotalQty(10);
            req.setPerCustomerLimit(1);
            return couponTemplateService.create(req);
        });

        MallMemberCouponRspDTO mc1 = mallMarketingService.claimCoupon(shopA, CUSTOMER, discountTpl.getId());
        MallMemberCouponRspDTO mc2 = mallMarketingService.claimCoupon(shopA, CUSTOMER, highThresholdTpl.getId());

        // 满减后 3 行金额分别为 9000、9000、9000；前两行适用 85 折券（小计 18000，85 折应减 2700，封顶 2000）
        List<PricingItemAfterFullReductionDTO> afterItems = List.of(
                new PricingItemAfterFullReductionDTO(101L, 1011L, 9000L),
                new PricingItemAfterFullReductionDTO(102L, 1021L, 9000L),
                new PricingItemAfterFullReductionDTO(103L, 1031L, 9000L));

        List<ApplicableCouponDTO> applicable = MerchantContext.callAs(A,
                () -> pricingApi.listApplicableCoupons(CUSTOMER, STORE_A1, afterItems));
        assertThat(applicable).hasSize(2);
        assertThat(applicable.get(0).getMemberCouponId()).isEqualTo(mc1.getId());
        assertThat(applicable.get(0).isUsable()).isTrue();
        assertThat(applicable.get(0).getEstimatedDiscountAmount()).isEqualTo(2000L);
        assertThat(applicable.get(1).getMemberCouponId()).isEqualTo(mc2.getId());
        assertThat(applicable.get(1).isUsable()).isFalse();
        assertThat(applicable.get(1).getUnusableReason()).contains("门槛");

        // 单券试算：商品 101、102 各分摊 1000，商品 103 分摊 0
        CouponQuoteDTO couponQuote = MerchantContext.callAs(A,
                () -> pricingApi.quoteCoupon(CUSTOMER, STORE_A1, mc1.getId(), afterItems));
        assertThat(couponQuote.getDiscountAmount()).isEqualTo(2000L);
        assertThat(couponQuote.getItemDiscounts()).extracting(LineDiscountDTO::getDiscountAmount)
                .containsExactly(1000L, 1000L, 0L);

        // 不可用券试算抛 202005
        assertThatThrownBy(() -> MerchantContext.callAs(A,
                () -> pricingApi.quoteCoupon(CUSTOMER, STORE_A1, mc2.getId(), afterItems)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MarketingErrorCode.COUPON_NOT_USABLE);
    }

    @Test
    void memberCouponLifecycleIdempotencyAndExpiryOnReturn() {
        CouponTemplateRspDTO tpl = MerchantContext.callAs(A, () -> {
            CouponTemplateSaveReqDTO req = new CouponTemplateSaveReqDTO();
            req.setName("通用券");
            req.setType(CouponType.AMOUNT_OFF);
            req.setThresholdAmount(0L);
            req.setDiscountAmount(1000L);
            req.setStoreScope(ScopeType.ALL);
            req.setProductScope(ScopeType.ALL);
            req.setValidType(ValidType.RELATIVE);
            req.setValidDays(3);
            req.setTotalQty(10);
            req.setPerCustomerLimit(2);
            return couponTemplateService.create(req);
        });
        long mcId = mallMarketingService.claimCoupon(shopA, CUSTOMER, tpl.getId()).getId();

        // lock 幂等
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            memberCouponApi.lock(CUSTOMER, mcId, 5001L);
            memberCouponApi.lock(CUSTOMER, mcId, 5001L);
        }));
        assertThat(couponStatus(mcId)).isEqualTo("LOCKED");

        // 其他订单不能锁同一张券
        assertThatThrownBy(() -> MerchantContext.runAs(A,
                () -> tx.executeWithoutResult(s -> memberCouponApi.lock(CUSTOMER, mcId, 5002L))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MarketingErrorCode.COUPON_STATUS_CONFLICT);

        // 商户 B 不能操作 A 的用户券
        assertThatThrownBy(() -> MerchantContext.runAs(B,
                () -> tx.executeWithoutResult(s -> memberCouponApi.use(mcId, 5001L))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);

        // release 释放回 UNUSED，且幂等
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            memberCouponApi.release(mcId, 5001L);
            memberCouponApi.release(mcId, 5001L);
        }));
        assertThat(couponStatus(mcId)).isEqualTo("UNUSED");

        // 再次 lock → use（幂等）→ 过期后 returnUsed 变为 EXPIRED（不延长有效期）
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            memberCouponApi.lock(CUSTOMER, mcId, 5003L);
            memberCouponApi.use(mcId, 5003L);
            memberCouponApi.use(mcId, 5003L);
        }));
        assertThat(couponStatus(mcId)).isEqualTo("USED");

        clock.advance(Duration.ofDays(4));
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            memberCouponApi.returnUsed(mcId, 5003L);
            memberCouponApi.returnUsed(mcId, 5003L);
        }));
        assertThat(couponStatus(mcId)).isEqualTo("EXPIRED");
    }

    @Test
    @Timeout(60)
    void concurrentLockAllowsOnlyOneOrderToUseCoupon() throws Exception {
        CouponTemplateRspDTO tpl = MerchantContext.callAs(A, () -> {
            CouponTemplateSaveReqDTO req = new CouponTemplateSaveReqDTO();
            req.setName("并发锁券测试");
            req.setType(CouponType.AMOUNT_OFF);
            req.setThresholdAmount(0L);
            req.setDiscountAmount(500L);
            req.setStoreScope(ScopeType.ALL);
            req.setProductScope(ScopeType.ALL);
            req.setValidType(ValidType.RELATIVE);
            req.setValidDays(7);
            req.setTotalQty(10);
            req.setPerCustomerLimit(1);
            return couponTemplateService.create(req);
        });
        long mcId = mallMarketingService.claimCoupon(shopA, CUSTOMER, tpl.getId()).getId();

        int threads = 6;
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long orderId = 6000L + i;
                Callable<Void> task = () -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        MerchantContext.runAs(A,
                                () -> tx.executeWithoutResult(s -> memberCouponApi.lock(CUSTOMER, mcId, orderId)));
                        succeeded.incrementAndGet();
                    } catch (BizException ex) {
                        if (ex.errorCode() == MarketingErrorCode.COUPON_STATUS_CONFLICT) {
                            conflicts.incrementAndGet();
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

        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(threads - 1);
        assertThat(couponStatus(mcId)).isEqualTo("LOCKED");
    }

    private String couponStatus(long mcId) {
        return jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?").param(mcId).query(String.class).single();
    }
}
