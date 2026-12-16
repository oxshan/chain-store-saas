package com.chainstore.order.service;

import com.chainstore.order.enums.TimeoutCancelOutcome;

/** 未支付订单超时取消处理服务（供 F13 延时消息消费与兜底扫描复用）。 */
public interface OrderUnpaidTimeoutService {

    /**
     * 切入目标商户上下文，尝试对未支付的 PAY 级订单执行超时取消并映射处理结果。
     *
     * @param merchantId 商户 ID
     * @param payOrderId PAY 级订单 ID
     * @return 处理结果枚举，指示调用方 ack 或重试
     */
    TimeoutCancelOutcome handleUnpaidTimeout(long merchantId, long payOrderId);
}
