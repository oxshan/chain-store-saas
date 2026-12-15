package com.chainstore.payment.api;

/** 渠道侧的订单支付状态。 */
public enum ChannelTradeStatus {

    /** 未支付（包括付款人正在支付、支付失败后还可以重试）。 */
    NOT_PAID,

    /** 已支付（之后发生过退款的也算；退款情况看退款单）。 */
    PAID,

    /** 已关闭，不能再支付。 */
    CLOSED
}
