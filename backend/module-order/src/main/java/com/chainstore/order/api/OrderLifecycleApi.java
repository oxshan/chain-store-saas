package com.chainstore.order.api;

/** F11 买家取消与 F13 超时取消共用的订单生命周期契约。 */
public interface OrderLifecycleApi {

    /**
     * 仅取消当前 {@code MerchantContext} 下的 PAY 级未支付订单。买家操作先校验归属，再判断状态。
     * F13 从延时消息或兜底扫描恢复商户，依据注入的 Clock 和订单当前的 expiredAt 复核是否已到期。
     *
     * <p>与 {@link OrderPayApi#markPaid} 竞争同一次 CREATED 状态变更，只允许一方成功。
     * 取消成功时由 ITEM 汇总到 SHOP、PAY，三级置 CANCELED，记录原因和取消时间。
     * 实现加入已有事务或新开事务，按每张 SHOP 回退实际占用的资源，任一步失败整体回滚：
     * <ul>
     *   <li>按原库存点、实际售卖 SKU 和数量调用
     *       {@code StockApi.restore(locationId, lines, ORDER_CANCEL_RETURN, shopOrderNo)}。</li>
     *   <li>自提单调用 {@code PickupSlotApi.release(shopOrderNo)}。</li>
     *   <li>有锁券时调用 {@code MemberCouponApi.release(memberCouponId, shopOrderId)}。</li>
     *   <li>有积分抵扣时调用 {@code PointsApi.returnUsed(memberId, pointsUsed, shopOrderNo)}。</li>
     * </ul>
     * 同事务逐级写 {@code ord_order_operate_log}，记录 STATUS_CHANGE、操作人、变更前后状态和原因。
     *
     * <p>已 CANCELED 时直接返回，包括买家取消后超时消息重投，保留首次原因和操作人，不重复回退或写日志。
     * 支付已成功（含 0 元单）时禁止取消，不回退任何资源。F13 对已支付等终态停止重试，
     * 对提前到达的消息保留到期处理机会，对未决并发冲突重新读取状态后重试。
     *
     * @param cancelReason BUYER_CANCEL 或 TIMEOUT
     * @param operatorType 买家取消为 CUSTOMER，超时取消为 SYSTEM，由服务端确定
     * @param operatorId 买家取消必须为登录顾客 ID，系统超时为 null
     * @throws com.chainstore.common.error.BizException {@link OrderErrorCode#INVALID_CANCEL_REQUEST} 原因与操作人组合非法；
     *         {@link OrderErrorCode#ORDER_NOT_FOUND} 订单不存在、跨商户、级别错误或买家不是订单顾客；
     *         {@link OrderErrorCode#ORDER_NOT_EXPIRED} TIMEOUT 时 CREATED 订单尚未到期；
     *         {@link OrderErrorCode#ORDER_CANCEL_NOT_ALLOWED} 已支付或其他不可取消状态；
     *         {@link OrderErrorCode#ORDER_STATUS_CONFLICT} 并发更新后仍无法确定结果
     */
    void cancelUnpaid(long payOrderId, String cancelReason, String operatorType, Long operatorId);
}
