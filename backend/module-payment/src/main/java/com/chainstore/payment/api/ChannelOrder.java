package com.chainstore.payment.api;

import java.time.LocalDateTime;

/**
 * 渠道侧的订单（查单结果，或支付成功通知的内容）。
 *
 * @param subMerchantId  商户在渠道侧的标识
 * @param payNo          支付单号
 * @param channelTradeNo 渠道的交易号（微信支付订单号）；未支付时为 null
 * @param status         支付状态
 * @param channelStatus  渠道原始的状态值（微信的 {@code trade_state}），只用于记录和排查
 * @param totalAmount    订单金额，分
 * @param paidAmount     付款人实付金额，分；未支付时为 null
 * @param paidAt         支付完成时间（Asia/Shanghai）；未支付时为 null
 * @param attach         下单时传的自定义数据；没传为 null
 */
public record ChannelOrder(String subMerchantId, String payNo, String channelTradeNo, ChannelTradeStatus status,
        String channelStatus, long totalAmount, Long paidAmount, LocalDateTime paidAt, String attach) {
}
