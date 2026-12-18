package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundSuccessHandler;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundExecutionService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AfterSaleRefundExecutionServiceImpl implements AfterSaleRefundExecutionService {

    private static final Set<String> MOCK_ENDPOINTS = Set.of(
            "http://localhost:8091", "http://127.0.0.1:8091", "http://mock-wechatpay:8091");

    private final PayRefundMapper refunds;
    private final PayPaymentMapper payments;
    private final PaymentSettlementService settlement;
    private final ObjectProvider<PaymentChannel> channels;
    private final ObjectProvider<AfterSaleRefundSuccessHandler> afterSaleRefundSuccessHandlers;
    private final WechatPayProperties properties;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public RefundStatus execute(String refundNo, long payOrderId, long afterSaleId, long amount) {
        return process(refundNo, payOrderId, afterSaleId, amount, true);
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public RefundStatus reconcile(String refundNo, long payOrderId, long afterSaleId, long amount) {
        return process(refundNo, payOrderId, afterSaleId, amount, false);
    }

    private RefundStatus process(String refundNo, long payOrderId, long afterSaleId, long amount, boolean submit) {
        long merchantId = MerchantContext.require();
        if (refundNo == null || refundNo.isBlank() || payOrderId <= 0 || afterSaleId <= 0 || amount <= 0) {
            throw new BizException(PaymentErrorCode.INVALID_REFUND_REQUEST);
        }
        PayPayment payment = payments.selectSuccessByPayOrderId(payOrderId);
        PayRefund refund = refunds.selectByRefundNo(refundNo);
        if (refund == null || !refundNo.equals(refund.getRefundNo())) {
            throw new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
        }
        if (refund.getRefundType() != RefundType.AFTER_SALE || !Long.valueOf(afterSaleId).equals(refund.getAfterSaleId())
                || refund.getPayOrderId() != payOrderId || refund.getAmount() != amount) {
            throw new BizException(PaymentErrorCode.REFUND_CONFLICT);
        }
        if (payment == null || payment.getStatus() != PaymentStatus.SUCCESS || !refund.getPaymentId().equals(payment.getId())
                || !refund.getSubMchid().equals(payment.getSubMchid())) {
            throw new BizException(PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
        if (refund.getStatus() != RefundStatus.PROCESSING) {
            if (refund.getStatus() == RefundStatus.SUCCESS) {
                notifyAfterSaleSuccess(refund);
            }
            return refund.getStatus();
        }
        if (payment.getPaidAmount() == null || payment.getPaidAmount() > payment.getAmount()
                || payment.getRefundedAmount() < 0 || payment.getPaidAmount() < amount
                || payment.getPaidAmount() - amount < payment.getRefundedAmount()) {
            throw new BizException(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
        }
        if (payment.getChannel() != PaymentChannelType.WECHAT_MOCK || !properties.mockSubMerchant()
                || properties.baseUrl() == null || !MOCK_ENDPOINTS.contains(properties.baseUrl())) {
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        PaymentChannel channel = channels.getIfAvailable();
        if (channel == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        }
        ChannelRefund result;
        try {
            result = channel.queryRefund(refund.getSubMchid(), refundNo);
        } catch (BizException failure) {
            if (failure.errorCode() != PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND) {
                throw failure;
            }
            if (!submit || refund.getChannelRefundNo() != null || !claim(refund)) {
                PayRefund latest = refunds.selectById(refund.getId());
                if (latest.getStatus() == RefundStatus.SUCCESS) {
                    notifyAfterSaleSuccess(latest);
                }
                return latest.getStatus();
            }
            result = send(channel, payment, refund);
        }
        if (result == null || result.status() == null || result.channelRefundNo() == null || result.channelRefundNo().isBlank()
                || !RefundResultValidator.matchesPayment(payment, result)
                || !RefundResultValidator.matchesRefund(payment, refund, result)) {
            throw new BizException(PaymentErrorCode.REFUND_CONFLICT);
        }
        if (result.status() == ChannelRefundStatus.SUCCESS || result.status() == ChannelRefundStatus.CLOSED) {
            if (settlement.settleRefundNotification(merchantId, result).getErrorMsg() != null) {
                throw new BizException(PaymentErrorCode.REFUND_CONFLICT);
            }
        } else if (refund.getChannelRefundNo() == null) {
            refunds.updateChannelRefundAccepted(refund.getId(), result.channelRefundNo(), LocalDateTime.now(clock));
        }
        PayRefund latest = refunds.selectById(refund.getId());
        if (latest.getStatus() == RefundStatus.SUCCESS) {
            notifyAfterSaleSuccess(latest);
        }
        return latest.getStatus();
    }

    private void notifyAfterSaleSuccess(PayRefund refund) {
        AfterSaleRefundSuccessHandler handler = afterSaleRefundSuccessHandlers.getIfAvailable();
        if (handler == null || refund == null || refund.getRefundType() != RefundType.AFTER_SALE
                || refund.getStatus() != RefundStatus.SUCCESS || refund.getAfterSaleId() == null) {
            return;
        }
        handler.onRefundSucceeded(
                refund.getPayOrderId(), refund.getAfterSaleId(), refund.getRefundNo(), refund.getAmount());
    }

    private boolean claim(PayRefund refund) {
        LocalDateTime now = LocalDateTime.now(clock);
        return refunds.claimAfterSale(refund.getId(), refund.getVersion(),
                now.minus(properties.timeout().multipliedBy(2)), now) == 1;
    }

    private ChannelRefund send(PaymentChannel channel, PayPayment payment, PayRefund refund) {
        RefundCommand command = new RefundCommand(refund.getSubMchid(), payment.getPayNo(), refund.getRefundNo(),
                refund.getAmount(), payment.getAmount(), refund.getReason(), properties.notifyUrl());
        ChannelRefund accepted;
        try {
            accepted = channel.refund(command);
        } catch (BizException failure) {
            if (failure.errorCode() != PaymentErrorCode.CHANNEL_UNAVAILABLE) {
                throw failure;
            }
            accepted = null;
        }
        if (accepted != null && accepted.status() == ChannelRefundStatus.PROCESSING) {
            return accepted;
        }
        return channel.queryRefund(refund.getSubMchid(), refund.getRefundNo());
    }
}
