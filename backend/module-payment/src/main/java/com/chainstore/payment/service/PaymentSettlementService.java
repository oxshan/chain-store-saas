package com.chainstore.payment.service;

import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.bo.SettlementOutcomeBO;

/** 支付入账与退款结果结算服务（被回调、主动查单、定时补偿复用）。 */
public interface PaymentSettlementService {

    /**
     * 结算已支付的渠道订单（内部切入 {@code MerchantContext.callAs(merchantId, ...)}）。
     */
    SettlementOutcomeBO settlePaidPayment(long merchantId, ChannelOrder channelOrder);

    /**
     * 结算退款结果通知（内部切入 {@code MerchantContext.callAs(merchantId, ...)}）。
     */
    SettlementOutcomeBO settleRefundNotification(long merchantId, ChannelRefund channelRefund);
}
