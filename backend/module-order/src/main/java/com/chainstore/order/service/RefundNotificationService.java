package com.chainstore.order.service;

public interface RefundNotificationService {

    /**
     * 退款成功落库并完成 {@link OrderAfterSaleService#synchronize} 后、关闭 SHOP / PAY 前同事务登记。
     * 按售后申请幂等。原路退回模板仅用于正现金退款，零现金或顾客缺少通知手机号时跳过。
     */
    void publishSucceeded(long shopId, long locationId, long customerId, long afterSaleId);
}
