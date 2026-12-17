package com.chainstore.order.service;

public interface RefundUsedPointsService {

    /**
     * 退款成功落库并执行 {@link OrderAfterSaleService#synchronize} 后，在关闭 SHOP / PAY 前同事务调用。
     * 按原售后单 ID 重试，异常时回滚整个退款事务。
     */
    void restore(long shopId, long locationId, long customerId, long afterSaleId);
}
