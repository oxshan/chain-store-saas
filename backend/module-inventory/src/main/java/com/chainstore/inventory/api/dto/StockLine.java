package com.chainstore.inventory.api.dto;

/**
 * 一行库存变动。
 *
 * @param skuId    实际售卖的 SKU ID（独立库存为门店副本 SKU，共享库存为总部 SKU；见 {@code product.api.SellableSku#skuId}）
 * @param quantity 数量，≥ 1
 */
public record StockLine(long skuId, int quantity) {

    public StockLine {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity 须 ≥ 1");
        }
    }
}
