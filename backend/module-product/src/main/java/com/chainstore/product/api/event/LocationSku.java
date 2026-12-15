package com.chainstore.product.api.event;

/**
 * {@link SellableSkusAdded} 的一行：某个库存点上新增的一个可售 SKU。
 *
 * @param locationId 记库存的库存点：独立库存为分店，共享库存为总部仓
 * @param hqSkuId    总部 SKU ID
 * @param skuId      该库存点实际售卖的 SKU ID（副本 SKU；共享库存模式同 {@code hqSkuId}），库存按它记账
 */
public record LocationSku(long locationId, long hqSkuId, long skuId) {
}
