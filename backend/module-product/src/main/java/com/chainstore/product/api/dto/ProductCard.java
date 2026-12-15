package com.chainstore.product.api.dto;

/**
 * C 端商品列表的卡片（某个门店看到的一个商品）。
 *
 * @param hqProductId        总部商品 ID；C 端商品链接、购物车都用它，切换门店不变
 * @param productId          实际售卖的商品 ID（独立库存为副本，共享库存同 {@code hqProductId}）
 * @param categoryId         分类 ID
 * @param title              标题
 * @param subtitle           副标题，可为空串
 * @param mainImageKey       主图 key（public 桶）
 * @param minPrice           在售 SKU 的最低售价（分）
 * @param minOriginalPrice   最低售价那个 SKU 的划线价（分），没有时为 0
 * @param fulfillmentType    履约方式
 * @param presaleLeadMinutes 提前预订时长（分钟），0 = 现货
 */
public record ProductCard(
        long hqProductId,
        long productId,
        long categoryId,
        String title,
        String subtitle,
        String mainImageKey,
        long minPrice,
        long minOriginalPrice,
        FulfillmentType fulfillmentType,
        int presaleLeadMinutes) {
}
