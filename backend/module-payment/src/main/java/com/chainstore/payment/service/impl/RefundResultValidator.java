package com.chainstore.payment.service.impl;

import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;

final class RefundResultValidator {

    private RefundResultValidator() {
    }

    static boolean matchesPayment(PayPayment payment, ChannelRefund result) {
        return payment.getPayNo().equals(result.payNo())
                && payment.getSubMchid().equals(result.subMerchantId())
                && payment.getAmount() == result.totalAmount()
                && (payment.getChannelTradeNo() == null || payment.getChannelTradeNo().equals(result.channelTradeNo()));
    }

    static boolean matchesRefund(PayPayment payment, PayRefund refund, ChannelRefund result) {
        if (!refund.getRefundNo().equals(result.refundNo())
                || !refund.getPaymentId().equals(payment.getId())
                || !refund.getPayOrderId().equals(payment.getPayOrderId())
                || !refund.getSubMchid().equals(payment.getSubMchid())
                || refund.getAmount() <= 0 || refund.getAmount() != result.refundAmount()) {
            return false;
        }
        if (refund.getRefundType() == RefundType.AFTER_SALE) {
            return payment.getStatus() == PaymentStatus.SUCCESS && refund.getAfterSaleId() != null
                    && (refund.getChannelRefundNo() == null
                            || refund.getChannelRefundNo().equals(result.channelRefundNo()));
        }
        return payment.getStatus() == PaymentStatus.CLOSED && refund.getAfterSaleId() == null;
    }
}
