package com.chainstore.payment.api;

import java.time.LocalDateTime;

/**
 * 渠道侧的退款单（申请 / 查询退款的结果，或退款结果通知的内容）。
 *
 * @param subMerchantId   商户在渠道侧的标识；申请和查询退款时渠道不返回，取请求里传的值
 * @param payNo           原支付单号
 * @param refundNo        退款单号
 * @param channelRefundNo 渠道的退款单号（微信支付退款单号）
 * @param channelTradeNo  渠道的交易号（微信支付订单号）
 * @param status          退款状态
 * @param refundAmount    退款金额，分
 * @param totalAmount     原订单金额，分
 * @param refundedAt      退款成功时间（Asia/Shanghai）；还没成功时为 null
 */
public record ChannelRefund(String subMerchantId, String payNo, String refundNo, String channelRefundNo, String channelTradeNo,
        ChannelRefundStatus status, long refundAmount, long totalAmount, LocalDateTime refundedAt) {
}
