package com.chainstore.mall.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品卡片（聚合商品信息与实时可售库存）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallProductCardRspDTO {

    private Long hqProductId;
    private Long productId;
    private Long categoryId;
    private String title;
    private String subtitle;
    private String mainImageKey;
    private String mainImageUrl;
    /** 最低售价（分） */
    private Long minPrice;
    /** 划线价（分），没有为 0 */
    private Long minOriginalPrice;
    private FulfillmentType fulfillmentType;

    @Builder.Default
    private List<String> fulfillmentLabels = new ArrayList<>();

    private Integer presaleLeadMinutes;
    private String presaleHint;
    /** 当前门店对应库存点的总可售库存；库存服务未接入时为 null */
    private Integer totalStock;
    private Boolean soldOut;
}
