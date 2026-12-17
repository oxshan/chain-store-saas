package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.mapper.RefundSuccessMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class AfterSaleRefundSuccessServiceImplTest {

    private final PayPaymentMapper payments = mock(PayPaymentMapper.class);
    private final PayRefundMapper refunds = mock(PayRefundMapper.class);
    private final RefundSuccessMapper successes = mock(RefundSuccessMapper.class);
    private final AfterSaleRefundSuccessServiceImpl service =
            new AfterSaleRefundSuccessServiceImpl(payments, refunds, successes);
    private final PayPayment payment = new PayPayment();
    private final PayRefund refund = new PayRefund();

    @BeforeEach
    void booked() {
        payment.setId(1L);
        payment.setPayOrderId(2L);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setSubMchid("sub");
        payment.setAmount(Long.MAX_VALUE);
        payment.setPaidAmount(Long.MAX_VALUE);
        payment.setRefundedAmount(Long.MAX_VALUE);
        refund.setId(3L);
        refund.setPaymentId(1L);
        refund.setPayOrderId(2L);
        refund.setAfterSaleId(4L);
        refund.setRefundNo("20261217000000000001");
        refund.setRefundType(RefundType.AFTER_SALE);
        refund.setStatus(RefundStatus.SUCCESS);
        refund.setRefundedAt(LocalDateTime.of(2026, 12, 17, 10, 0));
        refund.setSubMchid("sub");
        refund.setAmount(Long.MAX_VALUE);
        when(payments.lockSuccessByPayOrderId(2L)).thenReturn(payment);
        when(refunds.lockByAfterSaleId(4L)).thenReturn(List.of(refund));
        when(successes.lockSuccessfulRefunds(1L)).thenReturn(List.of(refund));
    }

    @Test
    void maximumAmountAndExcessLedgerRowsCannotOverflow() {
        assertThat(find()).contains(refund.getRefundedAt());
        when(successes.lockSuccessfulRefunds(1L)).thenReturn(List.of(refund, refund));
        assertThat(find()).isEmpty();
        payment.setRefundedAmount(Long.MAX_VALUE - 1);
        assertThat(find()).isEmpty();
    }

    @Test
    void inconsistentPaymentOrSubMerchantOrMissingSuccessTimeFailsClosed() {
        refund.setPaymentId(5L);
        assertThat(find()).isEmpty();
        refund.setPaymentId(1L);
        refund.setSubMchid("other");
        assertThat(find()).isEmpty();
        refund.setSubMchid("sub");
        refund.setRefundedAt(null);
        assertThat(find()).isEmpty();
        verifyNoInteractions(successes);
    }

    @Test
    void automaticTypeOrAmbiguousRegistrationsAreRejected() {
        refund.setRefundType(RefundType.CANCELED_RACE);
        assertThat(find()).isEmpty();
        refund.setRefundType(RefundType.AFTER_SALE);
        when(refunds.lockByAfterSaleId(4L)).thenReturn(List.of(refund, refund));
        assertThat(find()).isEmpty();
        verifyNoInteractions(successes);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void requiresPositiveCash(Long amount) {
        assertThatThrownBy(() -> MerchantContext.callAs(7L,
                () -> service.findRefundedAt(refund.getRefundNo(), 2L, 4L, amount)))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(PaymentErrorCode.INVALID_REFUND_REQUEST));
        verifyNoInteractions(payments, refunds, successes);
    }

    @Test
    void requiresMerchant() {
        assertThatThrownBy(() -> service.findRefundedAt(refund.getRefundNo(), 2L, 4L, Long.MAX_VALUE))
                .isInstanceOf(MissingMerchantContextException.class);
        verifyNoInteractions(payments, refunds, successes);
    }

    private Optional<LocalDateTime> find() {
        return MerchantContext.callAs(7L, () -> service.findRefundedAt(refund.getRefundNo(), 2L, 4L, Long.MAX_VALUE));
    }
}
