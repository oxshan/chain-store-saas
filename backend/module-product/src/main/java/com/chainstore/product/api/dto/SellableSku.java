package com.chainstore.product.api.dto;

import com.chainstore.product.api.SellableSkuApi;
import java.util.List;

/**
 * 某个门店实际售卖的 SKU（由 {@link SellableSkuApi#resolve} 解析得到）。独立库存模式是门店副本，
 * 共享库存模式是总部 SKU（此时 {@code productId = hqProductId}、{@code skuId = hqSkuId}）。
 * 下单、计价、写快照、扣库存都用它；订单 ITEM 的 {@code product_id / sku_id} 存实际售卖的，{@code hq_*} 存总部的。
 *
 * @param productId          实际售卖的商品 ID
 * @param skuId              实际售卖的 SKU ID；库存按它记账（{@code inv_sku_stock.sku_id}）
 * @param hqProductId        总部商品 ID（营销范围、统计、购物车用）
 * @param hqSkuId            总部 SKU ID
 * @param categoryId         分类 ID（分类属于商户，总部与副本共用）
 * @param title              商品标题（门店改过的话是门店的）
 * @param specText           规格展示文字，如「6寸 / 海盐橘子」；单规格商品为空串
 * @param imageKey           商品主图在 public 桶里的 key；转 URL 用 {@code ObjectStorage}
 * @param price              售价（分），门店改价后是门店价
 * @param originalPrice      划线价（分），没有时为 0
 * @param fulfillmentType    履约方式
 * @param presaleLeadMinutes 提前预订时长（分钟），0 = 现货
 * @param sevenDayReturn     是否支持七天无理由
 * @param freightTemplateId  运费模板 ID；仅自提商品可为 null
 * @param weightGrams        单件重量（克），≥ 0
 * @param onSale             当前能否购买：总部商品上架 且 副本上架（门店自己的上下架）且 SKU 为 ACTIVE。
 *                           总部下架时副本一律为 false
 * @param options            加购项定义，没有时为空列表
 */
public record SellableSku(
        long productId,
        long skuId,
        long hqProductId,
        long hqSkuId,
        long categoryId,
        String title,
        String specText,
        String imageKey,
        long price,
        long originalPrice,
        FulfillmentType fulfillmentType,
        int presaleLeadMinutes,
        boolean sevenDayReturn,
        Long freightTemplateId,
        int weightGrams,
        boolean onSale,
        List<ProductOption> options) {

    public SellableSku {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
