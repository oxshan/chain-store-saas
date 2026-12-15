package com.chainstore.marketing.api;

import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import java.util.List;

/**
 * 营销计价试算契约（供 F11 下单与确认订单页调用）。
 *
 * <p>只读试算，不要求事务；所有方法均在当前商户上下文（{@code MerchantContext}）中执行，
 * 无上下文时抛 {@code MissingMerchantContextException}。
 */
public interface MarketingPricingApi {

    /**
     * 满减试算：找出当前时间 ACTIVE 且适用 {@code storeId} 的满减活动，
     * 按活动适用商品分组计算每组商品小计，命中满足条件的最高档阶梯（减额不超过组小计），
     * 并按金额比例分摊到每个商品行（最后一行兜底尾差）。
     */
    FullReductionQuoteDTO quoteFullReduction(long storeId, List<PricingItemDTO> items);

    /**
     * 列出顾客在当前商户的所有有效期内 UNUSED 优惠券，结合门店、商品范围及满减后商品金额，
     * 返回可用状态、预计抵扣额与不可用原因（可用优先，按抵扣额降序、到期时间升序）。
     */
    List<ApplicableCouponDTO> listApplicableCoupons(
            long customerId, long storeId, List<PricingItemAfterFullReductionDTO> items);

    /**
     * 校验单张用户券是否可用并计算抵扣额及按商品行分摊额（最后一行兜底尾差）。
     * 不可用时抛 {@link com.chainstore.common.error.BizException}（{@link MarketingErrorCode}）。
     */
    CouponQuoteDTO quoteCoupon(
            long customerId, long storeId, long memberCouponId, List<PricingItemAfterFullReductionDTO> items);
}
