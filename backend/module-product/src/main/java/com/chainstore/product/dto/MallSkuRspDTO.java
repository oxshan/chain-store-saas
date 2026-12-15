package com.chainstore.product.dto;

import java.util.LinkedHashMap;
import lombok.Data;

/** C 端商品详情里的一个 SKU（门店实际售卖的）。 */
@Data
public class MallSkuRspDTO {

    /** 总部 SKU ID：加购物车用 */
    private Long hqSkuId;
    /** 实际售卖的 SKU ID（独立库存为门店副本），查库存用 */
    private Long skuId;
    /** 规格，按规格项顺序；单规格为 {} */
    private LinkedHashMap<String, String> spec;
    private String specText;
    /** 售价（分），门店改过价时为门店价 */
    private Long price;
    /** 划线价（分），没有时为 0 */
    private Long originalPrice;
    /** 是否可买（停用的规格为 false） */
    private Boolean onSale;
}
