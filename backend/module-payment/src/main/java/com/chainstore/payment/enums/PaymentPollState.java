package com.chainstore.payment.enums;

/** C 端支付结果页轮询态。 */
public enum PaymentPollState {

    /** 待支付 / 待确认，前端可继续短轮询。 */
    PENDING,

    /** 支付成功（含 0 元单），前端停止轮询并展示成功态。 */
    SUCCESS,

    /** 订单已取消或已关闭，前端停止轮询并展示关闭态。 */
    CLOSED
}
