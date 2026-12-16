package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.config.PaymentNoGenerator;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AfterSaleRefundServiceImplTest {

    private final PayPaymentMapper payments = mock(PayPaymentMapper.class);
    private final PayRefundMapper refunds = mock(PayRefundMapper.class);
    private final PaymentNoGenerator numbers = mock(PaymentNoGenerator.class);
    private final AfterSaleRefundServiceImpl service = new AfterSaleRefundServiceImpl(payments, refunds, numbers);

    @ParameterizedTest
    @CsvSource({",2,3", "0,2,3", "1,,3", "1,-2,3", "1,2,", "1,2,0", "1,2,-1"})
    void invalidAndZeroRequestsNeverAllocateNumbers(Long order, Long sale, Long amount) {
        MerchantContext.runAs(1L, () -> assertThatThrownBy(() -> service.register(order, sale, amount))
                .isInstanceOfSatisfying(BizException.class, error ->
                        assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.INVALID_REFUND_REQUEST)));
        verifyNoInteractions(payments, refunds, numbers);
    }

    @ParameterizedTest
    @CsvSource({",0", "100,", "100,-1", "100,101", "-1,0", "101,0"})
    void inconsistentBalancesFailClosed(Long paid, Long refunded) {
        payment(paid, refunded);
        reject(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
    }

    @Test
    void pendingCannotOverflowOrIncreaseQuota() {
        payment(100L, 0L);
        PayRefund pending = new PayRefund();
        pending.setPayOrderId(1L);
        when(refunds.lockPendingAfterSales(3L)).thenReturn(List.of(pending, pending));
        pending.setAmount(Long.MAX_VALUE);
        reject(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
        pending.setAmount(-1L);
        reject(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH);
    }

    @Test
    void multipleHistoricalRowsAreAmbiguous() {
        payment(100L, 0L);
        when(refunds.lockByAfterSaleId(2L)).thenReturn(List.of(new PayRefund(), new PayRefund()));
        reject(PaymentErrorCode.REFUND_CONFLICT);
    }

    private void payment(Long paid, Long refunded) {
        PayPayment payment = new PayPayment();
        payment.setId(3L);
        payment.setPayOrderId(1L);
        payment.setAmount(100L);
        payment.setPaidAmount(paid);
        payment.setRefundedAmount(refunded);
        when(payments.lockSuccessByPayOrderId(1L)).thenReturn(payment);
    }

    private void reject(PaymentErrorCode expected) {
        MerchantContext.runAs(1L, () -> assertThatThrownBy(() -> service.register(1L, 2L, 1L))
                .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.errorCode()).isEqualTo(expected)));
        verifyNoInteractions(numbers);
    }
}
