package com.chainstore.order.service;

import com.chainstore.order.api.AfterSaleRefundSuccessHandler;

/**
 * 售后退款成功统一结算编排服务：
 * <ul>
 *   <li>{@link #onRefundSucceeded}：正现金售后退款在支付侧真实入账 {@code SUCCESS} 后，独立 {@code READ_COMMITTED} 写事务完成全套订单侧结算；</li>
 *   <li>{@link #settleZeroCashRefund}：正实付订单上的 0 现金售后行在调用方 {@code READ_COMMITTED} 写事务内完成同事务结算。</li>
 * </ul>
 */
public interface AfterSaleRefundSettlementService extends AfterSaleRefundSuccessHandler {

    /**
     * 在调用方 {@code READ_COMMITTED} 写事务中结算正实付订单（{@code PAY.payAmount > 0}）上的 0 现金售后行。
     * 首次成功返回 {@code true}，已完结重放返回 {@code false}。
     */
    boolean settleZeroCashRefund(long shopId, long locationId, long customerId, long afterSaleId);
}
