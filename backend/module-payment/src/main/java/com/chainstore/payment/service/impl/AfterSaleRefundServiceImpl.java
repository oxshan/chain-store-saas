package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.config.PaymentNoGenerator;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundService;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AfterSaleRefundServiceImpl implements AfterSaleRefundService {

    private final PayPaymentMapper payments;
    private final PayRefundMapper refunds;
    private final PaymentNoGenerator numbers;

    public AfterSaleRefundServiceImpl(PayPaymentMapper payments, PayRefundMapper refunds,
            @Qualifier("refundNoGenerator") PaymentNoGenerator numbers) {
        this.payments = payments;
        this.refunds = refunds;
        this.numbers = numbers;
    }

    @Override
    @Transactional
    public String register(Long payOrderId, Long afterSaleId, Long amount) {
        MerchantContext.require();
        if (payOrderId == null || payOrderId <= 0 || afterSaleId == null || afterSaleId <= 0
                || amount == null || amount <= 0) {
            throw new BizException(PaymentErrorCode.INVALID_REFUND_REQUEST);
        }
        PayPayment payment = payments.lockSuccessByPayOrderId(payOrderId);
        if (payment == null) {
            throw new BizException(PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
        List<PayRefund> existing = refunds.lockByAfterSaleId(afterSaleId);
        if (!existing.isEmpty()) {
            PayRefund original = existing.getFirst();
            if (existing.size() != 1 || original.getRefundType() != RefundType.AFTER_SALE
                    || !payOrderId.equals(original.getPayOrderId()) || !payment.getId().equals(original.getPaymentId())
                    || !payment.getSubMchid().equals(original.getSubMchid()) || !amount.equals(original.getAmount())) {
                throw new BizException(PaymentErrorCode.REFUND_CONFLICT);
            }
            return original.getRefundNo();
        }
        checkQuota(payment, amount);
        PayRefund refund = new PayRefund();
        refund.setRefundNo(numbers.next());
        refund.setPaymentId(payment.getId());
        refund.setPayOrderId(payOrderId);
        refund.setAfterSaleId(afterSaleId);
        refund.setSubMchid(payment.getSubMchid());
        refund.setRefundType(RefundType.AFTER_SALE);
        refund.setStatus(RefundStatus.PROCESSING);
        refund.setAmount(amount);
        refund.setVersion(0);
        try {
            refunds.insert(refund);
        } catch (DuplicateKeyException conflict) {
            throw new BizException(PaymentErrorCode.REFUND_CONFLICT);
        }
        return refund.getRefundNo();
    }

    private void checkQuota(PayPayment payment, long amount) {
        Long paid = payment.getPaidAmount();
        Long refunded = payment.getRefundedAmount();
        if (paid == null || paid < 0 || paid > payment.getAmount()
                || refunded == null || refunded < 0 || refunded > paid) {
            throw new BizException(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
        }
        long remaining = paid - refunded;
        for (PayRefund pending : refunds.lockPendingAfterSales(payment.getId())) {
            if (!payment.getPayOrderId().equals(pending.getPayOrderId())
                    || pending.getAmount() <= 0 || pending.getAmount() > remaining) {
                throw new BizException(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
            }
            remaining -= pending.getAmount();
        }
        if (amount > remaining) {
            throw new BizException(PaymentErrorCode.REFUND_QUOTA_EXCEEDED);
        }
    }
}
