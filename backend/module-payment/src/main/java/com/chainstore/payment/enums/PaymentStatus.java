package com.chainstore.payment.enums;

/** 支付单状态（pay_payment.status）。 */
public enum PaymentStatus {

    /** 已创建，待付款人完成支付。 */
    CREATED,

    /** 支付成功。 */
    SUCCESS,

    /** 支付失败。 */
    FAILED,

    /** 已关闭（超时、重复支付或订单已取消竞态）。 */
    CLOSED
}
