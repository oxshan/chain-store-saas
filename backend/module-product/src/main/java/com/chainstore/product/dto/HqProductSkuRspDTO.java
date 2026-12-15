package com.chainstore.product.dto;

import com.chainstore.product.enums.SkuStatus;
import java.util.LinkedHashMap;
import lombok.Data;

/** 总部商品的 SKU（后台）。 */
@Data
public class HqProductSkuRspDTO {

    private Long id;
    /** 规格，按规格项顺序；单规格为 {} */
    private LinkedHashMap<String, String> spec;
    /** 展示文字，如「6寸 / 海盐橘子」；单规格为空串 */
    private String specText;
    private String skuCode;
    /** 划线价（分），0 = 无 */
    private Long originalPrice;
    /** 售价（分） */
    private Long price;
    private Integer weightGrams;
    private SkuStatus status;
}
