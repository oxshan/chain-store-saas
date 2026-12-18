package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundSuccessHandler;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;

class AfterSaleRefundExecutionServiceImplTest {

    private final PayRefundMapper refunds = mock(PayRefundMapper.class);
    private final PayPaymentMapper payments = mock(PayPaymentMapper.class);
    private final ObjectProvider<PaymentChannel> channels = mock();
    private final ObjectProvider<AfterSaleRefundSuccessHandler> handlers = mock();
    private final AfterSaleRefundSuccessHandler handler = mock(AfterSaleRefundSuccessHandler.class);
    private final WechatPayProperties properties = mock();
    private final AfterSaleRefundExecutionServiceImpl execution = new AfterSaleRefundExecutionServiceImpl(
            refunds, payments, mock(PaymentSettlementService.class), channels, handlers, properties, Clock.systemUTC());

    @ParameterizedTest
    @CsvSource({"WECHAT_PARTNER,true,http://localhost:8091", "WECHAT_MOCK,false,http://localhost:8091",
            "WECHAT_MOCK,true,https://api.mch.weixin.qq.com", "WECHAT_MOCK,true,http://localhost.example:8091"})
    void requiresBothMockPaymentAndMockDestination(PaymentChannelType type, boolean enabled, String url) {
        PayRefund refund = new PayRefund();
        refund.setRefundNo("refund");
        refund.setRefundType(RefundType.AFTER_SALE);
        refund.setStatus(RefundStatus.PROCESSING);
        refund.setPaymentId(4L);
        refund.setPayOrderId(1L);
        refund.setAfterSaleId(2L);
        refund.setAmount(3L);
        refund.setSubMchid("sub");
        when(refunds.selectByRefundNo("refund")).thenReturn(refund);
        PayPayment payment = new PayPayment();
        payment.setId(4L);
        payment.setPayOrderId(1L);
        payment.setSubMchid("sub");
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setAmount(3L);
        payment.setPaidAmount(3L);
        payment.setRefundedAmount(0L);
        payment.setChannel(type);
        when(payments.selectSuccessByPayOrderId(1L)).thenReturn(payment);
        when(properties.mockSubMerchant()).thenReturn(enabled);
        when(properties.baseUrl()).thenReturn(url);
        MerchantContext.runAs(1L, () -> assertThatThrownBy(() -> execution.execute("refund", 1, 2, 3))
                .isInstanceOfSatisfying(BizException.class, error ->
                        assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.CHANNEL_UNAVAILABLE)));
        verifyNoInteractions(channels);
    }

    @Test
    void alreadySucceededRefundStillNotifiesOrderHandlerOnReplay() {
        PayRefund refund = new PayRefund();
        refund.setRefundNo("refund");
        refund.setRefundType(RefundType.AFTER_SALE);
        refund.setStatus(RefundStatus.SUCCESS);
        refund.setPaymentId(4L);
        refund.setPayOrderId(1L);
        refund.setAfterSaleId(2L);
        refund.setAmount(3L);
        refund.setSubMchid("sub");
        when(refunds.selectByRefundNo("refund")).thenReturn(refund);
        PayPayment payment = new PayPayment();
        payment.setId(4L);
        payment.setPayOrderId(1L);
        payment.setSubMchid("sub");
        payment.setStatus(PaymentStatus.SUCCESS);
        when(payments.selectSuccessByPayOrderId(1L)).thenReturn(payment);
        when(handlers.getIfAvailable()).thenReturn(handler);

        MerchantContext.runAs(1L, () ->
                assertThat(execution.reconcile("refund", 1L, 2L, 3L)).isEqualTo(RefundStatus.SUCCESS));

        verify(handler).onRefundSucceeded(1L, 2L, "refund", 3L);
        verifyNoInteractions(channels);
    }
}
