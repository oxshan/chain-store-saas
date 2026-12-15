package com.chainstore.product.api;

import java.util.List;

/**
 * 某些库存点上新增了可售 SKU，需要为它们初始化 0 库存（data-model M3「下发：分店库存初始化为 0」）。
 *
 * <p>商品模块在以下时机发出：
 * <ul>
 *   <li>独立库存模式：总部商品<b>下发</b>到分店，为副本 SKU 建库存；</li>
 *   <li>独立库存模式：总部<b>新增 SKU</b> 后同步到副本，副本补建 SKU；</li>
 *   <li>共享库存模式：新建总部商品或新增总部 SKU，为总部仓建库存（还没有总部仓时不发）。</li>
 * </ul>
 *
 * @param hqProductId 总部商品 ID
 * @param skus        新增的可售 SKU，至少一条
 */
public record SellableSkusAdded(long hqProductId, List<LocationSku> skus) {

    public SellableSkusAdded {
        if (skus == null || skus.isEmpty()) {
            throw new IllegalArgumentException("skus 不能为空");
        }
        skus = List.copyOf(skus);
    }

    /**
     * @param locationId 记库存的库存点：独立库存为分店，共享库存为总部仓
     * @param hqSkuId    总部 SKU ID
     * @param skuId      该库存点实际售卖的 SKU ID（副本 SKU；共享库存模式同 {@code hqSkuId}），库存按它记账
     */
    public record LocationSku(long locationId, long hqSkuId, long skuId) {
    }
}
