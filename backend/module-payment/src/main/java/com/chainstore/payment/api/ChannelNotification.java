package com.chainstore.payment.api;

/**
 * 验签、解密后的渠道通知。
 *
 * <p>同一条通知可能收到多次（渠道重试、人工重发），{@code notificationId} 每次都一样；业务上按支付单号 / 退款单号和状态做幂等，
 * 不要依赖"只会收到一次"。
 *
 * @param notificationId 通知的唯一编号
 * @param type           通知类型
 * @param order          {@link Type#PAYMENT} 时是支付成功的订单，否则为 null
 * @param refund         {@link Type#REFUND} 时是退款单，否则为 null
 */
public record ChannelNotification(String notificationId, Type type, ChannelOrder order, ChannelRefund refund) {

    public enum Type {

        /** 支付成功。 */
        PAYMENT,

        /** 退款结果（成功、关闭或异常，看 {@link ChannelRefund#status()}）。 */
        REFUND
    }
}
