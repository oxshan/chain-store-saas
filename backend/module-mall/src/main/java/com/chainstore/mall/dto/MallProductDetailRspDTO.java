package com.chainstore.mall.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品详情（聚合商品信息、实时 SKU 库存、履约方式与提前预订提示）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallProductDetailRspDTO {

    private Long hqProductId;
    private Long productId;
    private Long categoryId;
    private String title;
    private String subtitle;
    private String mainImageKey;
    private String mainImageUrl;

    @Builder.Default
    private List<String> imageUrls = new ArrayList<>();

    @Builder.Default
    private List<String> imageKeys = new ArrayList<>();

    /** 最低售价（分） */
    private Long minPrice;
    /** 划线价（分），没有为 0 */
    private Long minOriginalPrice;
    private FulfillmentType fulfillmentType;

    @Builder.Default
    private List<String> fulfillmentLabels = new ArrayList<>();

    private Integer presaleLeadMinutes;
    private String presaleHint;
    private String detailHtml;
    private Boolean sevenDayReturn;
    private Integer totalStock;
    private Boolean soldOut;

    @Builder.Default
    private List<MallSkuRspDTO> skus = new ArrayList<>();
}
