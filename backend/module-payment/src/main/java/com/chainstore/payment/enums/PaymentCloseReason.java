package com.chainstore.payment.enums;

/** 支付单关闭原因（pay_payment.close_reason）。 */
public enum PaymentCloseReason {

    /** 渠道超时关闭。 */
    TIMEOUT,

    /** 同一订单已有其他支付单先成功，后到这笔关闭并触发自动原路退款。 */
    DUPLICATE_PAID,

    /** 订单已取消后收到支付成功通知，关闭并触发自动原路退款。 */
    ORDER_CANCELED
}
