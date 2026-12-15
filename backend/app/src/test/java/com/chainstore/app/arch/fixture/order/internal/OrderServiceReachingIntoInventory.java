package com.chainstore.app.arch.fixture.order.internal;

import com.chainstore.app.arch.fixture.inventory.internal.StockRepository;

/** 违规：直接用库存模块的 internal。 */
public class OrderServiceReachingIntoInventory {
    public int peek(long skuId) {
        return new StockRepository().load(skuId);
    }
}
