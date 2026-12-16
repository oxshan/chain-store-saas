package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.dto.RefundQuotaDTO;
import com.chainstore.payment.bo.RefundQuotaBO;
import java.math.BigInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RefundQuotaApiImplTest {

    @ParameterizedTest
    @CsvSource({
            "0, 0, 0, 0",
            "100, 33, 33, 34",
            "100, 100, 0, 0",
            "9223372036854775807, 1, 9223372036854775806, 0"
    })
    void subtractsEachAmountOnce(long paid, long refunded, BigInteger pending, long remaining) {
        assertThat(RefundQuotaApiImpl.calculate(snapshot(paid, refunded, pending)))
                .isEqualTo(new RefundQuotaDTO(11L, 22L, paid, refunded, pending.longValueExact(), remaining));
    }

    @ParameterizedTest
    @CsvSource({
            ", 0, 0",
            "-1, 0, 0",
            "100, -1, 0",
            "100, 0, -1",
            "100, 101, 0",
            "100, 99, 2",
            "9223372036854775807, 1, 9223372036854775807",
            "9223372036854775807, 0, 18446744073709551614"
    })
    void rejectsInconsistentAmountsWithoutOverflow(Long paid, long refunded, BigInteger pending) {
        assertThatThrownBy(() -> RefundQuotaApiImpl.calculate(snapshot(paid, refunded, pending)))
                .isInstanceOfSatisfying(BizException.class, error ->
                        assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH));
    }

    private static RefundQuotaBO snapshot(Long paid, long refunded, BigInteger pending) {
        RefundQuotaBO quota = new RefundQuotaBO();
        quota.setPayOrderId(11L);
        quota.setPaymentId(22L);
        quota.setPaidAmount(paid);
        quota.setRefundedAmount(refunded);
        quota.setPendingAmount(pending);
        return quota;
    }
}
