package com.chainstore.payment.enums;

/** 退款业务类型（pay_refund.refund_type）。 */
public enum RefundType {

    /** F15 售后退款。 */
    AFTER_SALE,

    /** 重复支付自动原路退款。 */
    DUPLICATE_PAYMENT,

    /** 订单已取消竞态自动原路退款。 */
    CANCELED_RACE
}
