package com.chainstore.order.service;

public interface RefundStockService {

    /**
     * 在退款成功落库、{@link OrderAfterSaleService#synchronize} 后，同一商户、同一事务内调用。
     * 须在关闭 SHOP / PAY 前执行，异常时整个事务回滚。重试沿用原售后单 ID。
     */
    void restore(long shopId, long locationId, long customerId, long afterSaleId);
}
