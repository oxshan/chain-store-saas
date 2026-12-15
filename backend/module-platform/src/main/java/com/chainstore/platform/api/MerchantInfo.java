package com.chainstore.platform.api;

import java.time.LocalDateTime;

/**
 * 商户基本信息。
 *
 * @param available 当前是否可用：状态为 ACTIVE 且套餐未到期
 */
public record MerchantInfo(
        long id,
        String shopCode,
        String name,
        String logoKey,
        BusinessMode businessMode,
        InventoryMode inventoryMode,
        boolean inventoryModeLocked,
        boolean expressEnabled,
        boolean pickupEnabled,
        MerchantStatus status,
        LocalDateTime planExpireAt,
        boolean available) {
}
