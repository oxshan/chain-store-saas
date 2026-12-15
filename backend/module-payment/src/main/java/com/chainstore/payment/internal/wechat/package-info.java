/**
 * 微信支付 APIv3 服务商模式的渠道实现：请求签名、应答与回调验签、回调报文解密。
 *
 * <p>协议依据微信支付服务商文档（pay.weixin.qq.com/doc/v3/partner）。本地和测试环境对接 {@code mock-services/wechatpay}，
 * 换成真实微信只需要改 {@code chainstore.payment.wechat.*} 配置。
 */
package com.chainstore.payment.internal.wechat;
