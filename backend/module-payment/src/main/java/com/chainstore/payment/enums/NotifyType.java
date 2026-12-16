package com.chainstore.payment.enums;

/** 渠道异步通知类型（pay_notify_log.notify_type）。 */
public enum NotifyType {

    /** 支付成功通知。 */
    PAYMENT,

    /** 退款结果通知。 */
    REFUND,

    /** 未能识别（如验签失败、报文解析失败）。 */
    UNKNOWN
}
