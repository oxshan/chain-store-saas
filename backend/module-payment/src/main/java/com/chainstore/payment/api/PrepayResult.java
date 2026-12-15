package com.chainstore.payment.api;

/**
 * 下单结果。
 *
 * @param payUrl   {@link PayScene#H5}：让付款人的浏览器跳转过去的支付地址；其他场景为 null。
 *                 地址不能改动，只允许在后面拼 {@code &redirect_url=<URL 编码后的返回地址>}
 * @param prepayId {@link PayScene#JSAPI}：预支付 ID；其他场景为 null
 */
public record PrepayResult(String payUrl, String prepayId) {
}
