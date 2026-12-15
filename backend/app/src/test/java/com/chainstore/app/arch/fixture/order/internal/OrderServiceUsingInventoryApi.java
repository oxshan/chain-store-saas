package com.chainstore.app.arch.fixture.order.internal;

import com.chainstore.app.arch.fixture.inventory.api.StockApi;

/** 合规：通过 api 包使用库存模块。 */
public class OrderServiceUsingInventoryApi {
    private final StockApi stock;

    public OrderServiceUsingInventoryApi(StockApi stock) {
        this.stock = stock;
    }

    public boolean inStock(long skuId) {
        return stock.available(skuId) > 0;
    }
}
