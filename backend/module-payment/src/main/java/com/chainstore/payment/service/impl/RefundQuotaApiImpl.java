package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.api.dto.RefundQuotaDTO;
import com.chainstore.payment.bo.RefundQuotaBO;
import com.chainstore.payment.mapper.RefundQuotaMapper;
import java.math.BigInteger;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RefundQuotaApiImpl implements RefundQuotaApi {

    private final RefundQuotaMapper quotas;

    @Override
    public Optional<RefundQuotaDTO> findByPayOrderId(long payOrderId) {
        return Optional.ofNullable(quotas.selectByPayOrderId(payOrderId)).map(RefundQuotaApiImpl::calculate);
    }

    static RefundQuotaDTO calculate(RefundQuotaBO quota) {
        Long paid = quota.getPaidAmount();
        Long refunded = quota.getRefundedAmount();
        BigInteger pending = quota.getPendingAmount();
        if (paid == null || paid < 0 || refunded == null || refunded < 0 || refunded > paid
                || pending.signum() < 0 || pending.compareTo(BigInteger.valueOf(paid - refunded)) > 0) {
            throw new BizException(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
        }
        long pendingAmount = pending.longValueExact();
        return new RefundQuotaDTO(quota.getPayOrderId(), quota.getPaymentId(), paid, refunded,
                pendingAmount, paid - refunded - pendingAmount);
    }
}
