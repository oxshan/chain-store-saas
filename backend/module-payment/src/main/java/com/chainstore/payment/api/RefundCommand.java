package com.chainstore.payment.api;

/**
 * 退款参数。
 *
 * @param subMerchantId 商户在渠道侧的标识（微信子商户号）
 * @param payNo         原支付单号
 * @param refundNo      退款单号，不超过 64 位，只能是数字、字母和 {@code _-|*@}；同一个退款单号只退一笔
 * @param refundAmount  本次退款金额，分，必须大于 0；累计不能超过订单金额
 * @param totalAmount   原订单金额，分
 * @param reason        退款原因，付款人可见，可空，不超过 80 个字节
 * @param notifyUrl     接收退款结果通知的完整地址，不能带参数
 */
public record RefundCommand(String subMerchantId, String payNo, String refundNo, long refundAmount, long totalAmount,
        String reason, String notifyUrl) {
}
