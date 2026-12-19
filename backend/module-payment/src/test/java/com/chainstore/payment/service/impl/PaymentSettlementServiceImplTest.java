package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.audit.AuditLogger;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.bo.SettlementOutcomeBO;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.AutoRefundService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class PaymentSettlementServiceImplTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-19T00:00:00Z"), ZoneId.of("Asia/Shanghai"));

    private PayPaymentMapper payments;
    private PayRefundMapper refunds;
    private OrderPayApi orderPayApi;
    private AutoRefundService autoRefundService;
    private AuditLogger auditLogger;
    private PaymentSettlementServiceImpl service;

    @BeforeEach
    void setUp() {
        payments = mock(PayPaymentMapper.class);
        refunds = mock(PayRefundMapper.class);
        orderPayApi = mock(OrderPayApi.class);
        autoRefundService = mock(AutoRefundService.class);
        auditLogger = mock(AuditLogger.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        service = new PaymentSettlementServiceImpl(
                payments, refunds, orderPayApi, autoRefundService, auditLogger, txManager, FIXED_CLOCK);
    }

    @Test
    void casMissUsesForUpdateCurrentReadToReturnDuplicateIgnoredOnConcurrentSuccess() {
        PayPayment created = payment(10L, "PAY001", 100L, PaymentStatus.CREATED, null);
        PayPayment committedSuccess = payment(10L, "PAY001", 100L, PaymentStatus.SUCCESS, null);
        ChannelOrder channelOrder = new ChannelOrder(
                "MOCK-shop", "PAY001", "WX_TRD_1", ChannelTradeStatus.PAID,
                "SUCCESS", 1000L, 1000L, LocalDateTime.of(2026, 12, 19, 8, 0), null);

        when(payments.selectByPayNo("PAY001")).thenReturn(created);
        when(payments.selectSuccessByPayOrderId(100L)).thenReturn(null);
        when(payments.markSuccessCas(eq(1L), eq(10L), eq(1000L), eq(1000L), eq("WX_TRD_1"), any(), any()))
                .thenReturn(0);
        when(payments.lockByPayNo("PAY001")).thenReturn(committedSuccess);

        SettlementOutcomeBO outcome = service.settlePaidPayment(1L, channelOrder);

        assertThat(outcome.getProcessResult()).isEqualTo("DUPLICATE_IGNORED");
        assertThat(outcome.getErrorMsg()).isNull();
        verify(payments).lockByPayNo("PAY001");
        verify(payments, never()).selectById(any());
        verify(orderPayApi, never()).markPaid(any(Long.class), any(), any());
    }

    @Test
    void casMissUsesForUpdateCurrentReadToTriggerAutoRefundWhenClosedByOrderCancel() {
        PayPayment created = payment(11L, "PAY002", 101L, PaymentStatus.CREATED, null);
        PayPayment committedClosed = payment(11L, "PAY002", 101L, PaymentStatus.CLOSED, PaymentCloseReason.ORDER_CANCELED);
        ChannelOrder channelOrder = new ChannelOrder(
                "MOCK-shop", "PAY002", "WX_TRD_2", ChannelTradeStatus.PAID,
                "SUCCESS", 1000L, 1000L, LocalDateTime.of(2026, 12, 19, 8, 0), null);

        when(payments.selectByPayNo("PAY002")).thenReturn(created);
        when(payments.selectSuccessByPayOrderId(101L)).thenReturn(null);
        when(payments.markSuccessCas(eq(1L), eq(11L), eq(1000L), eq(1000L), eq("WX_TRD_2"), any(), any()))
                .thenReturn(0);
        when(payments.lockByPayNo("PAY002")).thenReturn(committedClosed);

        SettlementOutcomeBO outcome = service.settlePaidPayment(1L, channelOrder);

        assertThat(outcome.getProcessResult()).isEqualTo("CANCELED_AUTO_REFUND");
        verify(payments).lockByPayNo("PAY002");
        verify(autoRefundService).triggerAutoRefund(
                eq(created), eq(channelOrder), eq(RefundType.CANCELED_RACE),
                eq(PaymentCloseReason.ORDER_CANCELED), any());
    }

    private static PayPayment payment(long id, String payNo, long payOrderId,
                                      PaymentStatus status, PaymentCloseReason closeReason) {
        PayPayment p = new PayPayment();
        p.setId(id);
        p.setPayNo(payNo);
        p.setPayOrderId(payOrderId);
        p.setSubMchid("MOCK-shop");
        p.setAmount(1000L);
        p.setStatus(status);
        p.setCloseReason(closeReason);
        return p;
    }
}
