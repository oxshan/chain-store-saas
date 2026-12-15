package com.chainstore.marketing.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单个商品行分摊到的优惠金额。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LineDiscountDTO {

    /** 对应入参列表的下标（从 0 开始）。 */
    private int itemIndex;

    /** 总部商品 ID。 */
    private long hqProductId;

    /** SKU ID。 */
    private long skuId;

    /** 分摊到该商品行的优惠金额，单位分。 */
    private long discountAmount;
}
