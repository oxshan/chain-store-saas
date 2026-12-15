package com.chainstore.inventory.api.dto;

import com.chainstore.inventory.api.InventoryErrorCode;

/**
 * 扣减失败时库存不足的一行，放在 {@link InventoryErrorCode#STOCK_NOT_ENOUGH} 异常的 {@code data} 里
 * （{@code BizException.data()} 为 {@code List<StockShortage>}，响应里是 {@code data: [...]}）。
 *
 * @param skuId     SKU ID（JSON 里是字符串）
 * @param requested 本次请求的数量（同一 SKU 多行已合并）
 * @param available 当前可售数量，≥ 0
 */
public record StockShortage(long skuId, int requested, int available) {
}
