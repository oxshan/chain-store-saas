package com.chainstore.payment.service.impl;

import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.bo.SettlementOutcomeBO;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AutoRefundService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class PaymentSettlementServiceImpl implements PaymentSettlementService {

    private static final int MAX_REFUND_AMOUNT_CAS_RETRIES = 3;

    private final PayPaymentMapper payments;
    private final PayRefundMapper refunds;
    private final OrderPayApi orderPayApi;
    private final AutoRefundService autoRefundService;
    private final AuditLogger auditLogger;
    private final TransactionTemplate requiredTx;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public PaymentSettlementServiceImpl(
            PayPaymentMapper payments,
            PayRefundMapper refunds,
            OrderPayApi orderPayApi,
            AutoRefundService autoRefundService,
            AuditLogger auditLogger,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.orderPayApi = orderPayApi;
        this.autoRefundService = autoRefundService;
        this.auditLogger = auditLogger;
        this.requiredTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    public SettlementOutcomeBO settlePaidPayment(long merchantId, ChannelOrder channelOrder) {
        long startNanos = System.nanoTime();
        return MerchantContext.callAs(merchantId, () -> settlePaidInsideMerchant(merchantId, channelOrder, startNanos));
    }

    private SettlementOutcomeBO settlePaidInsideMerchant(long merchantId, ChannelOrder channelOrder, long startNanos) {
        PayPayment payment = payments.selectByPayNo(channelOrder.payNo());
        if (payment == null) {
            return SettlementOutcomeBO.failed("支付单不存在");
        }

        if (!Objects.equals(payment.getSubMchid(), channelOrder.subMerchantId())
                || channelOrder.paidAmount() == null
                || !Objects.equals(payment.getAmount(), channelOrder.paidAmount())
                || channelOrder.totalAmount() != payment.getAmount()) {
            recordMismatchAudit(payment, channelOrder);
            long costMs = elapsedMs(startNanos);
            log.warn("payment.settle.mismatch merchantId={} payOrderId={} payNo={} expectedAmount={} paidAmount={} expectedSubMchid={} actualSubMchid={} costMs={}",
                    merchantId, payment.getPayOrderId(), payment.getPayNo(),
                    payment.getAmount(), channelOrder.paidAmount(),
                    payment.getSubMchid(), channelOrder.subMerchantId(), costMs);
            return SettlementOutcomeBO.failed("子商户号或实付金额与支付单不一致");
        }

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
        }

        if (payment.getStatus() == PaymentStatus.CLOSED) {
            return handleAlreadyClosed(payment, channelOrder);
        }

        try {
            SettlementOutcomeBO outcome = requiredTx.execute(status -> settleInTransaction(merchantId, payment, channelOrder));
            long costMs = elapsedMs(startNanos);
            log.info("payment.settle merchantId={} payOrderId={} payNo={} amount={} status={} costMs={}",
                    merchantId, payment.getPayOrderId(), payment.getPayNo(),
                    payment.getAmount(), outcome == null ? "UNKNOWN" : outcome.getProcessResult(), costMs);
            return outcome == null ? SettlementOutcomeBO.of("PROCESSED") : outcome;
        } catch (DuplicatePaymentSignal signal) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.DUPLICATE_PAYMENT, PaymentCloseReason.DUPLICATE_PAID,
                    "重复支付自动原路退款");
            return SettlementOutcomeBO.of("DUPLICATE_AUTO_REFUND");
        } catch (OrderCanceledRaceSignal signal) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.CANCELED_RACE, PaymentCloseReason.ORDER_CANCELED,
                    "订单已取消自动原路退款");
            return SettlementOutcomeBO.of("CANCELED_AUTO_REFUND");
        }
    }

    private SettlementOutcomeBO settleInTransaction(long merchantId, PayPayment payment, ChannelOrder channelOrder) {
        PayPayment existingSuccess = payments.selectSuccessByPayOrderId(payment.getPayOrderId());
        if (existingSuccess != null && !existingSuccess.getId().equals(payment.getId())) {
            throw new DuplicatePaymentSignal();
        }

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime paidAt = channelOrder.paidAt() != null ? channelOrder.paidAt() : now;
        int updated;
        try {
            updated = payments.markSuccessCas(
                    merchantId,
                    payment.getId(),
                    payment.getAmount(),
                    channelOrder.paidAmount(),
                    channelOrder.channelTradeNo(),
                    paidAt,
                    now);
        } catch (DuplicateKeyException e) {
            if (isSingleSuccessConflict(e)) {
                throw new DuplicatePaymentSignal();
            }
            throw e;
        }

        if (updated == 0) {
            PayPayment latest = payments.selectById(payment.getId());
            if (latest != null && latest.getStatus() == PaymentStatus.SUCCESS) {
                return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
            }
            if (latest != null && latest.getStatus() == PaymentStatus.CLOSED) {
                if (latest.getCloseReason() == PaymentCloseReason.DUPLICATE_PAID) {
                    throw new DuplicatePaymentSignal();
                }
                if (latest.getCloseReason() == PaymentCloseReason.ORDER_CANCELED) {
                    throw new OrderCanceledRaceSignal();
                }
                return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
            }
            throw new IllegalStateException("支付单入账 CAS 更新未命中: payNo=" + payment.getPayNo());
        }

        try {
            orderPayApi.markPaid(payment.getPayOrderId(), paidAt, payment.getPayNo());
        } catch (BizException e) {
            if (e.errorCode() == OrderErrorCode.ORDER_ALREADY_CANCELED) {
                throw new OrderCanceledRaceSignal();
            }
            throw e;
        }
        return SettlementOutcomeBO.of("PROCESSED");
    }

    private SettlementOutcomeBO handleAlreadyClosed(PayPayment payment, ChannelOrder channelOrder) {
        if (payment.getCloseReason() == PaymentCloseReason.DUPLICATE_PAID) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.DUPLICATE_PAYMENT, PaymentCloseReason.DUPLICATE_PAID,
                    "重复支付自动原路退款");
            return SettlementOutcomeBO.of("DUPLICATE_AUTO_REFUND");
        }
        if (payment.getCloseReason() == PaymentCloseReason.ORDER_CANCELED) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.CANCELED_RACE, PaymentCloseReason.ORDER_CANCELED,
                    "订单已取消自动原路退款");
            return SettlementOutcomeBO.of("CANCELED_AUTO_REFUND");
        }
        PayPayment existingSuccess = payments.selectSuccessByPayOrderId(payment.getPayOrderId());
        if (existingSuccess != null) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.DUPLICATE_PAYMENT, PaymentCloseReason.DUPLICATE_PAID,
                    "重复支付自动原路退款");
            return SettlementOutcomeBO.of("DUPLICATE_AUTO_REFUND");
        }
        PayOrderStatusDTO orderStatus = orderPayApi.getPayOrderStatus(payment.getPayOrderId());
        if (orderStatus.getStatus() == OrderStatus.CANCELED) {
            autoRefundService.triggerAutoRefund(
                    payment, channelOrder, RefundType.CANCELED_RACE, PaymentCloseReason.ORDER_CANCELED,
                    "订单已取消自动原路退款");
            return SettlementOutcomeBO.of("CANCELED_AUTO_REFUND");
        }
        return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
    }

    private void recordMismatchAudit(PayPayment payment, ChannelOrder channelOrder) {
        requiresNewTx.executeWithoutResult(status -> {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("payOrderId", payment.getPayOrderId().toString());
            detail.put("payNo", payment.getPayNo());
            detail.put("expectedSubMchid", payment.getSubMchid());
            detail.put("actualSubMchid", channelOrder.subMerchantId());
            detail.put("expectedAmount", payment.getAmount());
            detail.put("actualTotalAmount", channelOrder.totalAmount());
            detail.put("actualPaidAmount", channelOrder.paidAmount());
            detail.put("channelTradeNo", channelOrder.channelTradeNo());
            auditLogger.record("PAYMENT_VERIFY_MISMATCH", "PAY_PAYMENT", payment.getId(), detail);
        });
    }

    @Override
    public SettlementOutcomeBO settleRefundNotification(long merchantId, ChannelRefund channelRefund) {
        return MerchantContext.callAs(merchantId, () -> requiredTx.execute(status -> {
            PayRefund refund = refunds.selectByRefundNo(channelRefund.refundNo());
            if (refund == null) {
                return SettlementOutcomeBO.failed("退款单不存在");
            }
            if (refund.getStatus() != RefundStatus.PROCESSING) {
                return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
            }
            RefundStatus targetStatus = mapRefundStatus(channelRefund.status());
            if (targetStatus == null) {
                return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
            }

            LocalDateTime now = LocalDateTime.now(clock);
            PayPayment lockedPayment = null;
            if (refund.getRefundType() == RefundType.AFTER_SALE && targetStatus == RefundStatus.SUCCESS) {
                lockedPayment = payments.lockSuccessByPayOrderId(refund.getPayOrderId());
                if (lockedPayment == null || !lockedPayment.getId().equals(refund.getPaymentId())) {
                    return SettlementOutcomeBO.failed("关联支付单不存在");
                }
            }
            LocalDateTime refundedAt = targetStatus == RefundStatus.SUCCESS
                    ? (channelRefund.refundedAt() != null ? channelRefund.refundedAt() : now)
                    : null;
            int updated = refunds.updateRefundResultCas(
                    refund.getId(), targetStatus, channelRefund.channelRefundNo(), refundedAt, now);
            if (updated == 0) {
                return SettlementOutcomeBO.of("DUPLICATE_IGNORED");
            }

            if (lockedPayment != null) {
                if (payments.addRefundedAmountCas(lockedPayment.getId(), refund.getAmount(),
                        lockedPayment.getVersion(), now) != 1) {
                    throw new IllegalStateException("售后退款累计金额更新失败");
                }
            } else if (targetStatus == RefundStatus.SUCCESS) {
                accumulateRefundedAmount(refund.getPaymentId(), refund.getAmount(), now);
            }
            log.info("payment.refund.settle merchantId={} payOrderId={} refundNo={} amount={} status={}",
                    merchantId, refund.getPayOrderId(), refund.getRefundNo(), refund.getAmount(), targetStatus);
            return SettlementOutcomeBO.of("PROCESSED");
        }));
    }

    private void accumulateRefundedAmount(long paymentId, long deltaAmount, LocalDateTime now) {
        for (int attempt = 0; attempt < MAX_REFUND_AMOUNT_CAS_RETRIES; attempt++) {
            PayPayment payment = payments.selectById(paymentId);
            if (payment == null) {
                throw new IllegalStateException("关联支付单不存在: paymentId=" + paymentId);
            }
            int updated = payments.addRefundedAmountCas(payment.getId(), deltaAmount, payment.getVersion(), now);
            if (updated == 1) {
                return;
            }
        }
        throw new IllegalStateException("累加支付单已退金额失败（乐观锁冲突或超额）: paymentId=" + paymentId);
    }

    private static RefundStatus mapRefundStatus(ChannelRefundStatus channelStatus) {
        if (channelStatus == null || channelStatus == ChannelRefundStatus.PROCESSING) {
            return null;
        }
        return channelStatus == ChannelRefundStatus.SUCCESS ? RefundStatus.SUCCESS : RefundStatus.FAILED;
    }

    private static boolean isSingleSuccessConflict(DuplicateKeyException e) {
        String message = e.getMessage();
        return message != null && message.contains("uk_pay_payment_single_success");
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static final class DuplicatePaymentSignal extends RuntimeException {
    }

    private static final class OrderCanceledRaceSignal extends RuntimeException {
    }
}
