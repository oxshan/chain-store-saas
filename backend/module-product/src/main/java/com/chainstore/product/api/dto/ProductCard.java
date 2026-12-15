package com.chainstore.product.api.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * C 端商品列表的卡片（某个门店看到的一个商品）。字段都不为 null。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductCard {

    /** 总部商品 ID；C 端商品链接、购物车都用它，切换门店不变 */
    private Long hqProductId;

    /** 实际售卖的商品 ID（独立库存为副本，共享库存同 {@code hqProductId}） */
    private Long productId;

    @Builder.Default
    private List<Long> onSaleSkuIds = List.of();

    /** 分类 ID */
    private Long categoryId;

    /** 标题 */
    private String title;

    /** 副标题，可为空串 */
    private String subtitle;

    /** 主图 key（public 桶） */
    private String mainImageKey;

    /** 在售 SKU 的最低售价（分） */
    private Long minPrice;

    /** 最低售价那个 SKU 的划线价（分），没有时为 0 */
    private Long minOriginalPrice;

    /** 履约方式 */
    private FulfillmentType fulfillmentType;

    /** 提前预订时长（分钟），0 = 现货 */
    private Integer presaleLeadMinutes;
}
