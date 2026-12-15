package com.chainstore.marketing.service;

import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import java.util.List;

public interface MarketingPricingService {

    FullReductionQuoteDTO quoteFullReduction(long storeId, List<PricingItemDTO> items);

    List<ApplicableCouponDTO> listApplicableCoupons(
            long customerId, long storeId, List<PricingItemAfterFullReductionDTO> items);

    CouponQuoteDTO quoteCoupon(
            long customerId, long storeId, long memberCouponId, List<PricingItemAfterFullReductionDTO> items);
}
