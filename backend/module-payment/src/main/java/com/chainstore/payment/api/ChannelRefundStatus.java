package com.chainstore.payment.api;

/** 渠道侧的退款状态。 */
public enum ChannelRefundStatus {

    /** 已受理，处理中。 */
    PROCESSING,

    /** 退款成功。 */
    SUCCESS,

    /** 退款关闭（没有退成）。 */
    CLOSED,

    /** 退款异常（例如付款人的银行卡已注销），需要人工处理。 */
    ABNORMAL
}
