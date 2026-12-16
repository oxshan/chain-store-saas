package com.chainstore.payment.service;

import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;

/**
 * 自动原路退款统一收口服务：处理重复支付（DUPLICATE_PAYMENT）与取消竞态（CANCELED_RACE）。
 * 负责在独立事务内关单、幂等落库 {@code pay_refund} 与 {@code sys_audit_log} 告警，并调用渠道发起原路退款。
 */
public interface AutoRefundService {

    PayRefund triggerAutoRefund(
            PayPayment payment,
            ChannelOrder channelOrder,
            RefundType refundType,
            PaymentCloseReason closeReason,
            String reason);
}
