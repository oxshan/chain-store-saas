package archfixture.order.service.impl;

import archfixture.inventory.internal.StockRepository;

/** 违规：直接依赖库存模块的 internal 包。 */
public class OrderServiceReachingIntoInventory {
    public int peek(long skuId) {
        return new StockRepository().load(skuId);
    }
}
