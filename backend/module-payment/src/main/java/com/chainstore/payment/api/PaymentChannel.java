package com.chainstore.payment.api;

/**
 * 支付渠道：屏蔽具体渠道（目前是微信支付服务商模式）的协议细节——签名、验签、报文加解密都在实现里。
 *
 * <p>约定：
 * <ul>
 *   <li>金额一律是分（{@code long}）；</li>
 *   <li>{@code subMerchantId} 是商户在渠道侧的标识（微信的子商户号 {@code sub_mchid}，即 {@code plat_merchant.wx_sub_mchid}），
 *       由调用方按当前商户查出来传入——渠道不读商户上下文，也不访问任何表；</li>
 *   <li>{@code payNo} / {@code refundNo} 是我们自己的支付单号、退款单号（渠道侧的"商户订单号""商户退款单号"），也是防重的业务唯一键：
 *       同一个单号重复下单 / 退款，渠道只受理一笔；</li>
 *   <li>出错抛 {@link com.chainstore.common.error.BizException}，错误码见 {@link PaymentErrorCode}。</li>
 * </ul>
 *
 * <p>下单和退款的最终结果以渠道的异步通知（{@link #parseNotification}）和主动查询（{@link #queryOrder}、{@link #queryRefund}）为准；
 * 通知可能重复、可能丢，调用方必须幂等处理并用查询补偿。支付失败或用户取消时渠道不会通知。
 */
public interface PaymentChannel {

    /** 下单，拿到拉起支付用的地址（H5）或预支付 ID（JSAPI）。未支付时用相同参数重复下单会返回同一笔。 */
    PrepayResult prepay(PrepayCommand command);

    /**
     * 按支付单号查询订单。
     *
     * @throws com.chainstore.common.error.BizException {@link PaymentErrorCode#CHANNEL_ORDER_NOT_FOUND}：渠道侧没有这笔订单
     */
    ChannelOrder queryOrder(String subMerchantId, String payNo);

    /**
     * 关闭未支付的订单；已经关闭的再关一次也算成功。
     *
     * @throws com.chainstore.common.error.BizException {@link PaymentErrorCode#CHANNEL_ORDER_PAID}：订单已支付，不能关闭
     */
    void closeOrder(String subMerchantId, String payNo);

    /** 申请退款。返回"已受理"（通常是 {@link ChannelRefundStatus#PROCESSING}），不代表已经退款成功。 */
    ChannelRefund refund(RefundCommand command);

    /**
     * 按退款单号查询退款。
     *
     * @throws com.chainstore.common.error.BizException {@link PaymentErrorCode#CHANNEL_REFUND_NOT_FOUND}：渠道侧没有这笔退款
     */
    ChannelRefund queryRefund(String subMerchantId, String refundNo);

    /**
     * 验签并解密渠道的异步通知。
     *
     * @throws com.chainstore.common.error.BizException {@link PaymentErrorCode#NOTIFICATION_INVALID}：验签或解密失败；
     *         此时回调接口必须应答失败（HTTP 4xx / 5xx），不能处理通知内容
     */
    ChannelNotification parseNotification(NotificationRequest request);
}
