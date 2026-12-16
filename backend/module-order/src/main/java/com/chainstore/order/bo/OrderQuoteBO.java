package com.chainstore.order.bo;

import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.order.service.impl.PricingAmounts;
import java.util.List;
import lombok.Data;

@Data
public class OrderQuoteBO {
    private final List<PricingAmounts> items;
    private final PricingAmounts totals;
    private final List<ApplicableCouponDTO> coupons;
    private final PointsQuoteDTO maxPoints;
    private final String promotionDetail;
}
