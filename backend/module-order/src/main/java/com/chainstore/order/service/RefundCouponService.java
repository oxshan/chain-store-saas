package com.chainstore.order.service;

public interface RefundCouponService {

    /**
     * 退款成功落库并完成 {@link OrderAfterSaleService#synchronize} 后，在关闭 SHOP / PAY 前同事务调用。
     * 仅整单退完时返还原券，异常随成功入账一起回滚，重试沿用原售后单 ID。
     */
    void returnIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId);
}
