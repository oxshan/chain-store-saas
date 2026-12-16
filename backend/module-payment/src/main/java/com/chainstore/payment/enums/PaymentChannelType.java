package com.chainstore.payment.enums;

/** 支付渠道类型（pay_payment.channel / pay_notify_log.channel）。 */
public enum PaymentChannelType {

    /** 微信支付模拟服务（开发与测试环境）。 */
    WECHAT_MOCK,

    /** 微信支付服务商模式（生产环境）。 */
    WECHAT_PARTNER
}
