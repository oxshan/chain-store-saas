package com.chainstore.product.api.event;

import java.util.List;

/**
 * 某些库存点上新增了可售 SKU，需要为它们初始化 0 库存（data-model M3「下发：分店库存初始化为 0」）。
 * 由 {@link com.chainstore.product.api.SellableSkusAddedListener} 在同一事务里同步通知，不走 MQ。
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
}
