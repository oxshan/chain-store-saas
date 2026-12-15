package com.chainstore.mall.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品详情 SKU（含实时库存与售罄标记）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallSkuRspDTO {

    private Long skuId;
    private Long hqSkuId;
    private String specText;
    private String imageKey;
    /** 售价（分） */
    private Long price;
    /** 划线价（分），没有为 0 */
    private Long originalPrice;
    private Boolean onSale;
    /** 实时可售库存；库存服务未接入时为 null */
    private Integer availableStock;
    private Boolean soldOut;

    @Builder.Default
    private List<MallSkuOptionRspDTO> options = new ArrayList<>();
}
