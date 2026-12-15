package com.chainstore.product.api.dto;

import java.util.List;

/**
 * C 端商品详情（某个门店看到的一个商品）。不含库存：C 端浏览（F10）用 {@code inventory.api.StockApi} 自己补。
 *
 * @param card       卡片信息
 * @param imageKeys  轮播图 key，按顺序；没有时为空列表
 * @param detailHtml 详情富文本（已在保存时清洗过）
 * @param sevenDayReturn 是否支持七天无理由
 * @param skus       所有 SKU（含已停用的，{@link SellableSku#onSale()} 区分），按设置顺序；规格选择器用
 */
public record ProductDetail(
        ProductCard card,
        List<String> imageKeys,
        String detailHtml,
        boolean sevenDayReturn,
        List<SellableSku> skus) {

    public ProductDetail {
        imageKeys = imageKeys == null ? List.of() : List.copyOf(imageKeys);
        skus = skus == null ? List.of() : List.copyOf(skus);
    }
}
