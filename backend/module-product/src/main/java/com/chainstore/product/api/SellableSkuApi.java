package com.chainstore.product.api;

import com.chainstore.product.api.dto.SellableSku;
import java.util.Collection;
import java.util.Map;

/**
 * 把总部 SKU 解析成某个门店实际售卖的 SKU（PRD R3 / R4）。购物车存的是总部 SKU，结算和下单时按当前门店解析。
 *
 * <p>要求已在商户上下文里（{@code MerchantContext}），只能查到当前商户的商品。只读，不要求调用方事务；
 * 下单时在订单事务里调用即可，读到的是事务内的一致数据。
 */
public interface SellableSkuApi {

    /**
     * 按商户库存模式解析：
     * <ul>
     *   <li>独立库存模式（含单店商户）：取该门店的副本 SKU（{@code prd_sku.source_sku_id = hqSkuId 且 location_id = storeId}）；</li>
     *   <li>共享库存模式：直接取总部 SKU，{@code storeId} 不影响结果（所有门店同价同货）。</li>
     * </ul>
     * 已下架的也会返回（{@link SellableSku#onSale()} = false），由调用方决定提示「已下架」还是从结算里剔除。
     *
     * @param hqSkuIds 总部 SKU ID，可重复（按去重处理）；为空时返回空 Map
     * @param storeId  顾客当前选择的门店（{@code store_location.id}，类型为 STORE）
     * @return key = 总部 SKU ID。解析不到的不在 Map 里：总部 SKU 不存在 / 已删除 / 属于别的商户，
     *         或独立库存模式下该商品还没下发到这个门店（或已停止下发）。调用方把缺失的当作「商品已失效」
     */
    Map<Long, SellableSku> resolve(Collection<Long> hqSkuIds, long storeId);
}
