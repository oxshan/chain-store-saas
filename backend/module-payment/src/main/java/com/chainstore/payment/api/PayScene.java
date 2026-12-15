package com.chainstore.payment.api;

/** 支付场景。 */
public enum PayScene {

    /** 手机浏览器里的 H5 支付：下单返回一个跳转地址。 */
    H5,

    /** 微信内（公众号 / 小程序）支付：下单返回预支付 ID，需要付款人的 openid。第一期 C 端不使用。 */
    JSAPI
}
