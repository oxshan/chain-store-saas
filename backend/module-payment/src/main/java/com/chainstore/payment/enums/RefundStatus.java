package com.chainstore.payment.enums;

/** 退款单状态（pay_refund.status）。 */
public enum RefundStatus {

    /** 退款处理中。 */
    PROCESSING,

    /** 退款成功。 */
    SUCCESS,

    /** 退款失败或异常。 */
    FAILED
}
