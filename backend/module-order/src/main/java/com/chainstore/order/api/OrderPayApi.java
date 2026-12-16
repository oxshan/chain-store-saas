package com.chainstore.order.api;

import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import java.time.LocalDateTime;

/**
 * F12 支付接入。调用方必须先建立可信的 {@code MerchantContext}，回调按支付记录恢复商户。
 * 只按当前商户及 {@code level = PAY} 定位订单，其他商户、错误级别和不存在均抛
 * {@link OrderErrorCode#ORDER_NOT_FOUND}。
 */
public interface OrderPayApi {

    /**
     * 只读查询，无需事务。仅返回 CREATED、实付大于 0 且当前时间早于 expiredAt 的订单。
     * C 端发起支付时必须校验登录顾客与订单顾客一致，他人订单按不存在处理。
     * 摘要仅供发起支付，以 payAmount（分）作为渠道订单金额，不重新计价，也不锁定订单状态。
     *
     * @throws com.chainstore.common.error.BizException {@link OrderErrorCode#ORDER_NOT_FOUND} 订单不可见；
     *         {@link OrderErrorCode#ORDER_STATUS_CONFLICT} 非 CREATED；
     *         {@link OrderErrorCode#ORDER_NOT_PAYABLE} 已到期或实付不为正
     */
    PayOrderSummaryDTO getPayOrderForPayment(long payOrderId);

    /**
     * 只读查询，无需事务。支持查询 CREATED / PAID / CANCELED 等全部状态的 PAY 级订单
     * 及关联首张 SHOP 订单的履约摘要，供 C 端支付收银台与支付结果页展示。
     * 若当前线程存在登录用户，必须为顾客且与订单顾客一致，否则按不存在处理。
     *
     * @throws com.chainstore.common.error.BizException {@link OrderErrorCode#ORDER_NOT_FOUND} 订单不可见
     */
    PayOrderStatusDTO getPayOrderStatus(long payOrderId);

    /**
     * 确认渠道支付成功。实现方法必须声明 {@code @Transactional(propagation = Propagation.MANDATORY)}，
     * 加入 F12 回调或查单补偿事务。F12 负责核对订单和金额、按 payNo 去重并保证每个 PAY 只有一笔成功。
     *
     * <p>与 {@link OrderLifecycleApi#cancelUnpaid} 互斥，按实际状态裁决，不能因回调到达时已过期就拒绝入账。
     * 首次从 CREATED 转为 PAID 时按 ITEM → SHOP → PAY 汇总，记录支付时间，
     * 按用券店铺单调用 {@code MemberCouponApi.use(memberCouponId, shopOrderId)}，
     * 逐级写 {@code ord_order_operate_log}（STATUS_CHANGE，关联 payNo）。
     * 同事务通过 {@code MqOutbox} 按 PAY 单号唯一登记 {@code order-paid} 事件，
     * 携带商户和订单标识，供积分发放、核销码生成和通知幂等消费。任一步失败整体回滚。
     *
     * <p>已 PAID 幂等返回，不改首次支付信息，不重复核券、写日志或发事件。
     * 0 元单在创建事务内直接完成上述状态变更、核券、日志与事件，无需渠道支付或虚构 payNo。
     *
     * @param paidAt 渠道支付成功时间（Asia/Shanghai）
     * @param payNo 本次支付尝试的支付单号
     * @throws com.chainstore.common.error.BizException {@link OrderErrorCode#ORDER_NOT_FOUND} 订单不可见；
     *         {@link OrderErrorCode#ORDER_ALREADY_CANCELED} 取消先成功，F12 在事务回滚后另行发起原路退款补偿；
     *         {@link OrderErrorCode#ORDER_STATUS_CONFLICT} 其他状态冲突，不作为已取消的退款信号
     */
    void markPaid(long payOrderId, LocalDateTime paidAt, String payNo);
}
