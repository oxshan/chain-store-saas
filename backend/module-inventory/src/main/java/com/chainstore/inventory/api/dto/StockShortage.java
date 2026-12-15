package com.chainstore.inventory.api.dto;

import com.chainstore.inventory.api.InventoryErrorCode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 扣减失败时库存不足的一行，放在 {@link InventoryErrorCode#STOCK_NOT_ENOUGH} 异常的 {@code data} 里
 * （{@code BizException.data()} 为 {@code List<StockShortage>}，响应里是 {@code data: [...]}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockShortage {

    /** SKU ID（JSON 里是字符串） */
    private Long skuId;

    /** 本次请求的数量（同一 SKU 多行已合并） */
    private Integer requested;

    /** 当前可售数量，≥ 0 */
    private Integer available;
}
