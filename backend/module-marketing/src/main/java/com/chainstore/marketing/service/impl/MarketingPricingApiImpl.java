package com.chainstore.marketing.service.impl;

import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import com.chainstore.marketing.service.MarketingPricingService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MarketingPricingApiImpl implements MarketingPricingApi {

    private final MarketingPricingService pricingService;

    public MarketingPricingApiImpl(MarketingPricingService pricingService) {
        this.pricingService = pricingService;
    }

    @Override
    public FullReductionQuoteDTO quoteFullReduction(long storeId, List<PricingItemDTO> items) {
        return pricingService.quoteFullReduction(storeId, items);
    }

    @Override
    public List<ApplicableCouponDTO> listApplicableCoupons(
            long customerId, long storeId, List<PricingItemAfterFullReductionDTO> items) {
        return pricingService.listApplicableCoupons(customerId, storeId, items);
    }

    @Override
    public CouponQuoteDTO quoteCoupon(
            long customerId, long storeId, long memberCouponId, List<PricingItemAfterFullReductionDTO> items) {
        return pricingService.quoteCoupon(customerId, storeId, memberCouponId, items);
    }
}
