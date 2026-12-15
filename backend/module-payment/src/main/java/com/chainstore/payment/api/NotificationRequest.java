package com.chainstore.payment.api;

/**
 * 渠道回调请求的原始内容，由回调接口原样取出后交给 {@link PaymentChannel#parseNotification}。
 *
 * <p>{@code body} 必须是请求体的原文：先解析成对象再序列化回去会让验签失败。
 *
 * @param serial    请求头 {@code Wechatpay-Serial}：签名所用平台证书的序列号
 * @param timestamp 请求头 {@code Wechatpay-Timestamp}
 * @param nonce     请求头 {@code Wechatpay-Nonce}
 * @param signature 请求头 {@code Wechatpay-Signature}
 * @param body      请求体原文（UTF-8）
 */
public record NotificationRequest(String serial, String timestamp, String nonce, String signature, String body) {
}
