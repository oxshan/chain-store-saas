package com.chainstore.marketing.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 优惠券试算商品行入参（满减后的金额）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PricingItemAfterFullReductionDTO {

    /** 总部商品 ID（匹配券适用商品范围）。 */
    private long hqProductId;

    /** 实际售卖 SKU ID。 */
    private long skuId;

    /** 扣减满减分摊后的商品行金额，单位分，须 >= 0。 */
    private long payableAmount;
}
