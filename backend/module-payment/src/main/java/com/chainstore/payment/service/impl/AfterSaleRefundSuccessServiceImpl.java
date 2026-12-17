package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.mapper.RefundSuccessMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundSuccessService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AfterSaleRefundSuccessServiceImpl implements AfterSaleRefundSuccessService {

    private final PayPaymentMapper payments;
    private final PayRefundMapper refunds;
    private final RefundSuccessMapper successes;

    @Override
    @Transactional
    public Optional<LocalDateTime> findRefundedAt(String refundNo, Long payOrderId, Long afterSaleId, Long expectedAmount) {
        MerchantContext.require();
        if (refundNo == null || refundNo.isBlank() || payOrderId == null || payOrderId <= 0
                || afterSaleId == null || afterSaleId <= 0 || expectedAmount == null || expectedAmount <= 0) {
            throw new BizException(PaymentErrorCode.INVALID_REFUND_REQUEST);
        }

        PayPayment payment = payments.lockSuccessByPayOrderId(payOrderId);
        if (payment == null || payment.getStatus() != PaymentStatus.SUCCESS
                || !payOrderId.equals(payment.getPayOrderId()) || payment.getSubMchid() == null
                || payment.getSubMchid().isBlank()) {
            return Optional.empty();
        }
        List<PayRefund> registrations = refunds.lockByAfterSaleId(afterSaleId);
        if (registrations.size() != 1) {
            return Optional.empty();
        }
        PayRefund refund = registrations.getFirst();
        if (refund.getRefundType() != RefundType.AFTER_SALE || refund.getStatus() != RefundStatus.SUCCESS
                || !refundNo.equals(refund.getRefundNo()) || !afterSaleId.equals(refund.getAfterSaleId())
                || !payOrderId.equals(refund.getPayOrderId()) || !payment.getId().equals(refund.getPaymentId())
                || !payment.getSubMchid().equals(refund.getSubMchid()) || !expectedAmount.equals(refund.getAmount())
                || refund.getRefundedAt() == null || !isBooked(payment, refund)) {
            return Optional.empty();
        }
        return Optional.of(refund.getRefundedAt());
    }

    private boolean isBooked(PayPayment payment, PayRefund target) {
        Long paid = payment.getPaidAmount();
        Long booked = payment.getRefundedAmount();
        if (paid == null || paid > payment.getAmount() || booked == null || booked > paid || booked < target.getAmount()) {
            return false;
        }
        // 逐笔扣减避免合计溢出，也防止另一笔同额退款掩盖少入账。
        long remaining = booked;
        boolean found = false;
        for (PayRefund row : successes.lockSuccessfulRefunds(payment.getId())) {
            if (row.getRefundType() != RefundType.AFTER_SALE || row.getAmount() <= 0 || row.getAmount() > remaining) {
                return false;
            }
            remaining -= row.getAmount();
            if (target.getId().equals(row.getId())) {
                found = true;
            }
        }
        return found && remaining == 0;
    }
}
