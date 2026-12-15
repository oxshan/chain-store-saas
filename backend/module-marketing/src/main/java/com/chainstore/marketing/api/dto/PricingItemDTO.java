package com.chainstore.marketing.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 满减试算商品行入参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PricingItemDTO {

    /** 总部商品 ID（匹配活动适用商品范围）。 */
    private long hqProductId;

    /** 实际售卖 SKU ID（透传用于分摊明细对应）。 */
    private long skuId;

    /** 商品行小计（单价 × 数量），单位分，须 >= 0。 */
    private long lineAmount;
}
