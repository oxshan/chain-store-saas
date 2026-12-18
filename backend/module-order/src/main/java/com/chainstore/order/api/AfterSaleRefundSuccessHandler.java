package com.chainstore.order.api;

/**
 * 支付模块在售后退款真实入账 {@code SUCCESS} 后通知订单模块执行同事务统一结算的回调契约。
 */
public interface AfterSaleRefundSuccessHandler {

    /**
     * 在当前 {@code MerchantContext} 中触发订单侧售后退款成功统一结算与权益回退。
     * 首次入账结算返回 {@code true}，已完结重放返回 {@code false}。
     */
    boolean onRefundSucceeded(long payOrderId, long afterSaleId, String refundNo, long refundAmount);
}
