package com.chainstore.order.api;

import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 订单模块调用支付模块处理售后退款的跨模块网关契约（由 {@code module-payment} 实现）。
 */
public interface AfterSaleRefundGateway {

    /**
     * 在当前商户与调用方事务中登记一笔售后退款单，按售后单幂等返回退款单号。
     */
    String register(long payOrderId, long afterSaleId, long amount);

    /**
     * 在无外层事务（{@code Propagation.NEVER}）下执行售后退款提交或状态查询，绝不在持锁事务中发网络请求。
     */
    AfterSaleRefundChannelStatus execute(String refundNo, long payOrderId, long afterSaleId, long amount);

    /**
     * 在无外层事务（{@code Propagation.NEVER}）下仅执行渠道查单补偿，不发起新的退款提交。
     */
    AfterSaleRefundChannelStatus reconcile(String refundNo, long payOrderId, long afterSaleId, long amount);

    /**
     * 核验当前商户指定售后退款单在支付侧是否已真实入账 {@code SUCCESS}，仅已核验入账时返回退款成功时间。
     */
    Optional<LocalDateTime> findRefundedAt(String refundNo, long payOrderId, long afterSaleId, long expectedAmount);
}
