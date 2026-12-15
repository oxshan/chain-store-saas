package com.chainstore.product.dto;

import com.chainstore.product.enums.SkuStatus;
import lombok.Data;

/** 门店商品的 SKU。 */
@Data
public class BranchProductSkuRspDTO {

    /** 副本 SKU ID */
    private Long id;
    private Long hqSkuId;
    private String specText;
    /** 本店售价（分） */
    private Long price;
    /** 总部售价（分） */
    private Long hqPrice;
    private Long originalPrice;
    private SkuStatus status;
    /** 本店是否改过这个 SKU 的售价 */
    private Boolean priceOverridden;
}
