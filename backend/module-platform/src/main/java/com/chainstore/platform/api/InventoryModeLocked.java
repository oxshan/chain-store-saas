package com.chainstore.platform.api;

/**
 * 商户库存模式首次锁定事件。
 *
 * @param merchantId    商户 ID
 * @param inventoryMode 锁定后的库存模式（SHARED / PER_STORE）
 */
public record InventoryModeLocked(long merchantId, InventoryMode inventoryMode) {
}
