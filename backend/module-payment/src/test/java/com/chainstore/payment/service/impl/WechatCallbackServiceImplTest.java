package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundSuccessHandler;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.bo.CallbackOutcomeBO;
import com.chainstore.payment.bo.SettlementOutcomeBO;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.PaymentNotifyLogService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class WechatCallbackServiceImplTest {

    private final ObjectProvider<PaymentChannel> channelProvider = mock();
    private final PaymentChannel channel = mock(PaymentChannel.class);
    private final WechatPayProperties properties = mock(WechatPayProperties.class);
    private final PayPaymentMapper payments = mock(PayPaymentMapper.class);
    private final PayRefundMapper refunds = mock(PayRefundMapper.class);
    private final PaymentSettlementService settlementService = mock(PaymentSettlementService.class);
    private final PaymentNotifyLogService notifyLogService = mock(PaymentNotifyLogService.class);
    private final ObjectProvider<AfterSaleRefundSuccessHandler> handlerProvider = mock();
    private final AfterSaleRefundSuccessHandler handler = mock(AfterSaleRefundSuccessHandler.class);

    private final WechatCallbackServiceImpl service = new WechatCallbackServiceImpl(
            channelProvider, properties, payments, refunds, settlementService, notifyLogService, handlerProvider);

    @BeforeEach
    void setUp() {
        when(properties.mockSubMerchant()).thenReturn(true);
        when(channelProvider.getIfAvailable()).thenReturn(channel);
        when(handlerProvider.getIfAvailable()).thenReturn(handler);
    }

    @Test
    void triggersOrderHandlerInsideMerchantContextAfterAfterSaleSuccess() {
        ChannelRefund channelRefund = new ChannelRefund(
                "sub", "PAY1", "RF1", "CH1", "TR1", ChannelRefundStatus.SUCCESS, 50L, 100L, LocalDateTime.now());
        NotificationRequest request = new NotificationRequest("s", "1", "n", "sig", "{}");
        when(channel.parseNotification(request))
                .thenReturn(new ChannelNotification("N1", ChannelNotification.Type.REFUND, null, channelRefund));
        PayRefund lookup = afterSaleRefund(RefundStatus.PROCESSING);
        PayRefund settled = afterSaleRefund(RefundStatus.SUCCESS);
        when(refunds.selectMerchantLookupByRefundNo("RF1")).thenReturn(lookup);
        when(settlementService.settleRefundNotification(99L, channelRefund))
                .thenReturn(SettlementOutcomeBO.of("PROCESSED"));
        when(refunds.selectByRefundNo("RF1")).thenReturn(settled);
        when(handler.onRefundSucceeded(10L, 20L, "RF1", 50L)).thenAnswer(call -> {
            assertThat(MerchantContext.get()).isEqualTo(99L);
            return true;
        });

        CallbackOutcomeBO outcome = service.handleNotification(request);

        assertThat(outcome.getHttpStatus()).isEqualTo(200);
        verify(handler).onRefundSucceeded(10L, 20L, "RF1", 50L);
        verify(notifyLogService).record(any(), any(), eq("N1"), eq("RF1"), eq("{}"),
                eq(true), eq("PROCESSED"), eq(null), anyInt());
    }

    @Test
    void retryAfterPreviousOrderFailurePromotesDuplicateIgnoredToProcessed() {
        ChannelRefund channelRefund = new ChannelRefund(
                "sub", "PAY1", "RF1", "CH1", "TR1", ChannelRefundStatus.SUCCESS, 50L, 100L, LocalDateTime.now());
        NotificationRequest request = new NotificationRequest("s", "1", "n", "sig", "{}");
        when(channel.parseNotification(request))
                .thenReturn(new ChannelNotification("N2", ChannelNotification.Type.REFUND, null, channelRefund));
        PayRefund settled = afterSaleRefund(RefundStatus.SUCCESS);
        when(refunds.selectMerchantLookupByRefundNo("RF1")).thenReturn(settled);
        when(settlementService.settleRefundNotification(99L, channelRefund))
                .thenReturn(SettlementOutcomeBO.of("DUPLICATE_IGNORED"));
        when(refunds.selectByRefundNo("RF1")).thenReturn(settled);
        when(handler.onRefundSucceeded(10L, 20L, "RF1", 50L)).thenReturn(true);

        CallbackOutcomeBO outcome = service.handleNotification(request);

        assertThat(outcome.getHttpStatus()).isEqualTo(200);
        verify(notifyLogService).record(any(), any(), eq("N2"), eq("RF1"), eq("{}"),
                eq(true), eq("PROCESSED"), eq(null), anyInt());
    }

    @Test
    void returns500WhenOrderHandlerFailsSoChannelRetries() {
        ChannelRefund channelRefund = new ChannelRefund(
                "sub", "PAY1", "RF1", "CH1", "TR1", ChannelRefundStatus.SUCCESS, 50L, 100L, LocalDateTime.now());
        NotificationRequest request = new NotificationRequest("s", "1", "n", "sig", "{}");
        when(channel.parseNotification(request))
                .thenReturn(new ChannelNotification("N3", ChannelNotification.Type.REFUND, null, channelRefund));
        PayRefund settled = afterSaleRefund(RefundStatus.SUCCESS);
        when(refunds.selectMerchantLookupByRefundNo("RF1")).thenReturn(settled);
        when(settlementService.settleRefundNotification(99L, channelRefund))
                .thenReturn(SettlementOutcomeBO.of("PROCESSED"));
        when(refunds.selectByRefundNo("RF1")).thenReturn(settled);
        when(handler.onRefundSucceeded(10L, 20L, "RF1", 50L)).thenThrow(new IllegalStateException("coupon failure"));

        CallbackOutcomeBO outcome = service.handleNotification(request);

        assertThat(outcome.getHttpStatus()).isEqualTo(500);
        verify(notifyLogService).record(any(), any(), eq("N3"), eq("RF1"), eq("{}"),
                eq(true), eq("FAILED"), eq("coupon failure"), anyInt());
    }

    @Test
    void skipsOrderHandlerForAutoRefundFailedSettlementOrClosedNotification() {
        ChannelRefund closed = new ChannelRefund(
                "sub", "PAY1", "RF1", "CH1", "TR1", ChannelRefundStatus.CLOSED, 50L, 100L, null);
        NotificationRequest reqClosed = new NotificationRequest("s", "1", "n", "sig1", "{}");
        when(channel.parseNotification(reqClosed))
                .thenReturn(new ChannelNotification("N4", ChannelNotification.Type.REFUND, null, closed));
        when(refunds.selectMerchantLookupByRefundNo("RF1")).thenReturn(afterSaleRefund(RefundStatus.PROCESSING));
        when(settlementService.settleRefundNotification(99L, closed))
                .thenReturn(SettlementOutcomeBO.of("PROCESSED"));

        assertThat(service.handleNotification(reqClosed).getHttpStatus()).isEqualTo(200);

        ChannelRefund autoSuccess = new ChannelRefund(
                "sub", "PAY1", "RF_AUTO", "CH2", "TR1", ChannelRefundStatus.SUCCESS, 100L, 100L, LocalDateTime.now());
        NotificationRequest reqAuto = new NotificationRequest("s", "1", "n", "sig2", "{}");
        when(channel.parseNotification(reqAuto))
                .thenReturn(new ChannelNotification("N5", ChannelNotification.Type.REFUND, null, autoSuccess));
        PayRefund auto = afterSaleRefund(RefundStatus.SUCCESS);
        auto.setRefundNo("RF_AUTO");
        auto.setRefundType(RefundType.DUPLICATE_PAYMENT);
        auto.setAfterSaleId(null);
        when(refunds.selectMerchantLookupByRefundNo("RF_AUTO")).thenReturn(auto);
        when(settlementService.settleRefundNotification(99L, autoSuccess))
                .thenReturn(SettlementOutcomeBO.of("PROCESSED"));
        when(refunds.selectByRefundNo("RF_AUTO")).thenReturn(auto);

        assertThat(service.handleNotification(reqAuto).getHttpStatus()).isEqualTo(200);

        ChannelRefund mismatch = new ChannelRefund(
                "sub", "PAY1", "RF_BAD", "CH3", "TR1", ChannelRefundStatus.SUCCESS, 999L, 100L, LocalDateTime.now());
        NotificationRequest reqBad = new NotificationRequest("s", "1", "n", "sig3", "{}");
        when(channel.parseNotification(reqBad))
                .thenReturn(new ChannelNotification("N6", ChannelNotification.Type.REFUND, null, mismatch));
        when(refunds.selectMerchantLookupByRefundNo("RF_BAD")).thenReturn(afterSaleRefund(RefundStatus.PROCESSING));
        when(settlementService.settleRefundNotification(99L, mismatch))
                .thenReturn(SettlementOutcomeBO.failed("金额不符"));

        assertThat(service.handleNotification(reqBad).getHttpStatus()).isEqualTo(200);
        verifyNoInteractions(handler);
        verify(notifyLogService, org.mockito.Mockito.times(3)).record(
                any(), any(), any(), any(), any(), anyBoolean(), any(), any(), anyInt());
    }

    private static PayRefund afterSaleRefund(RefundStatus status) {
        PayRefund refund = new PayRefund();
        refund.setMerchantId(99L);
        refund.setPayOrderId(10L);
        refund.setAfterSaleId(20L);
        refund.setRefundNo("RF1");
        refund.setRefundType(RefundType.AFTER_SALE);
        refund.setStatus(status);
        refund.setAmount(50L);
        return refund;
    }
}
