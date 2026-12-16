package com.chainstore.payment.service.impl;

import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.config.PaymentNoGenerator;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AutoRefundService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 统一收口重复支付（DUPLICATE_PAYMENT）与取消竞态（CANCELED_RACE）自动原路退款。
 */
@Slf4j
@Service
public class AutoRefundServiceImpl implements AutoRefundService {

    private final PayPaymentMapper payments;
    private final PayRefundMapper refunds;
    private final PaymentNoGenerator refundNoGenerator;
    private final ObjectProvider<PaymentChannel> paymentChannelProvider;
    private final WechatPayProperties wechatPayProperties;
    private final AuditLogger auditLogger;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public AutoRefundServiceImpl(
            PayPaymentMapper payments,
            PayRefundMapper refunds,
            @Qualifier("refundNoGenerator") PaymentNoGenerator refundNoGenerator,
            ObjectProvider<PaymentChannel> paymentChannelProvider,
            WechatPayProperties wechatPayProperties,
            AuditLogger auditLogger,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.refundNoGenerator = refundNoGenerator;
        this.paymentChannelProvider = paymentChannelProvider;
        this.wechatPayProperties = wechatPayProperties;
        this.auditLogger = auditLogger;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    public PayRefund triggerAutoRefund(
            PayPayment payment,
            ChannelOrder channelOrder,
            RefundType refundType,
            PaymentCloseReason closeReason,
            String reason) {
        long merchantId = MerchantContext.require();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime paidAt = channelOrder.paidAt() != null ? channelOrder.paidAt() : now;

        PayRefund refund = requiresNewTx.execute(status -> {
            payments.markClosedFromCreated(
                    payment.getId(),
                    closeReason,
                    channelOrder.paidAmount(),
                    channelOrder.channelTradeNo(),
                    paidAt,
                    now);

            PayRefund existing = refunds.selectAutoRefundByPaymentIdAndType(payment.getId(), refundType);
            if (existing != null) {
                return existing;
            }

            PayRefund created = new PayRefund();
            created.setRefundNo(refundNoGenerator.next());
            created.setPaymentId(payment.getId());
            created.setPayOrderId(payment.getPayOrderId());
            created.setAfterSaleId(null);
            created.setSubMchid(payment.getSubMchid());
            created.setRefundType(refundType);
            created.setAmount(payment.getAmount());
            created.setStatus(RefundStatus.PROCESSING);
            created.setReason(reason);
            created.setVersion(0);
            refunds.insert(created);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("payOrderId", payment.getPayOrderId().toString());
            detail.put("payNo", payment.getPayNo());
            detail.put("refundNo", created.getRefundNo());
            detail.put("refundType", refundType.name());
            detail.put("closeReason", closeReason.name());
            detail.put("amount", payment.getAmount());
            detail.put("channelTradeNo", channelOrder.channelTradeNo());
            String action = refundType == RefundType.DUPLICATE_PAYMENT
                    ? "PAYMENT_DUPLICATE_AUTO_REFUND"
                    : "PAYMENT_CANCELED_AUTO_REFUND";
            auditLogger.record(action, "PAY_PAYMENT", payment.getId(), detail);
            return created;
        });

        if (refund == null) {
            throw new IllegalStateException("自动退款记录创建失败: payNo=" + payment.getPayNo());
        }

        if (refund.getStatus() == RefundStatus.PROCESSING) {
            invokeChannelRefund(merchantId, payment, refund);
        }

        log.warn("payment.auto_refund merchantId={} payOrderId={} payNo={} refundNo={} refundType={} closeReason={} amount={}",
                merchantId, payment.getPayOrderId(), payment.getPayNo(), refund.getRefundNo(),
                refundType, closeReason, refund.getAmount());
        return refund;
    }

    private void invokeChannelRefund(long merchantId, PayPayment payment, PayRefund refund) {
        PaymentChannel channel = paymentChannelProvider.getIfAvailable();
        if (channel == null) {
            log.error("payment.auto_refund.channel_unavailable merchantId={} payNo={} refundNo={}",
                    merchantId, payment.getPayNo(), refund.getRefundNo());
            return;
        }
        try {
            RefundCommand command = new RefundCommand(
                    refund.getSubMchid(),
                    payment.getPayNo(),
                    refund.getRefundNo(),
                    refund.getAmount(),
                    payment.getAmount(),
                    refund.getReason(),
                    wechatPayProperties.notifyUrl());
            ChannelRefund channelRefund = channel.refund(command);
            if (channelRefund != null && channelRefund.channelRefundNo() != null) {
                requiresNewTx.executeWithoutResult(status -> refunds.updateChannelRefundAccepted(
                        refund.getId(), channelRefund.channelRefundNo(), LocalDateTime.now(clock)));
            }
        } catch (RuntimeException e) {
            log.error("payment.auto_refund.channel_failed merchantId={} payNo={} refundNo={} err={}",
                    merchantId, payment.getPayNo(), refund.getRefundNo(), e.getMessage(), e);
        }
    }
}
