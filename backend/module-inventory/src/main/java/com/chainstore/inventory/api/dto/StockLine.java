package com.chainstore.inventory.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一行库存变动。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockLine {

    /** 实际售卖的 SKU ID（独立库存为门店副本 SKU，共享库存为总部 SKU；即 {@code product.api.dto.SellableSku#skuId}） */
    private Long skuId;

    /** 数量，≥ 1；不合法时 {@code StockApi} 抛 {@link IllegalArgumentException} */
    private Integer quantity;
}
