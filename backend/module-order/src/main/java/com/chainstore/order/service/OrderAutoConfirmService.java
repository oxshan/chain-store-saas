package com.chainstore.order.service;

/** 发货后自动确认收货与签收缩短倒计时服务（要求调用方已在 {@code MerchantContext} 内）。 */
public interface OrderAutoConfirmService {

    /**
     * 若店铺单处于 {@code SHIPPED} 且已到达 {@code expired_at}，推进三级订单至 {@code RECEIVED} 并设置售后期。
     *
     * @param shopOrderId SHOP 级订单 ID
     * @return 本次是否实际完成了自动确认收货（不满足条件或已处理时幂等返回 {@code false}）
     */
    boolean autoConfirmIfExpired(long shopOrderId);

    /**
     * 当快递店铺单已全发完（{@code SHIPPED}）且全部 {@code DELIVERY} 包裹均已签收时，
     * 将自动确认截止时间缩短为 {@code min(原 expired_at, max(signedAt) + signed_auto_confirm_days)}
     * 并标记 {@code status_ex = SIGNED_AUTO_CONFIRM}。
     *
     * @param shopOrderId SHOP 级订单 ID
     * @return 本次是否实际缩短了截止时间（未全签收、未全发完或无需缩短时幂等返回 {@code false}）
     */
    boolean shortenConfirmDeadlineOnAllSigned(long shopOrderId);
}
