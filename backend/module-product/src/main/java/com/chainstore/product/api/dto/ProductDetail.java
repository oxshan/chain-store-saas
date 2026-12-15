package com.chainstore.product.api.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * C 端商品详情（某个门店看到的一个商品）。不含库存：C 端浏览（F10）用 {@code inventory.api.StockApi} 自己补。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductDetail {

    /** 卡片信息 */
    private ProductCard card;

    /** 轮播图 key，按顺序；没有时为空列表 */
    @Builder.Default
    private List<String> imageKeys = new ArrayList<>();

    /** 详情富文本（已在保存时清洗过） */
    private String detailHtml;

    /** 是否支持七天无理由 */
    private Boolean sevenDayReturn;

    /** 所有 SKU（含已停用的，用 {@code onSale} 区分），按设置顺序；规格选择器用 */
    @Builder.Default
    private List<SellableSku> skus = new ArrayList<>();
}
