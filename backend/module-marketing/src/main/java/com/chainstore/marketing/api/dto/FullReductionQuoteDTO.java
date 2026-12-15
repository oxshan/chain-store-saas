package com.chainstore.marketing.api.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 满减试算结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FullReductionQuoteDTO {

    /** 总满减金额，单位分。 */
    private long totalDiscountAmount;

    /** 命中的满减活动摘要列表。 */
    private List<FullReductionHitDTO> hits;

    /** 与入参 items 一一对应的商品行满减分摊明细。 */
    private List<LineDiscountDTO> itemDiscounts;
}
