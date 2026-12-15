package com.chainstore.marketing.api.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单张用户券试算结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponQuoteDTO {

    private long memberCouponId;
    private long templateId;
    private String templateName;
    /** 总抵扣金额，单位分。 */
    private long discountAmount;
    /** 与入参 items 一一对应的商品行抵扣分摊明细。 */
    private List<LineDiscountDTO> itemDiscounts;
}
