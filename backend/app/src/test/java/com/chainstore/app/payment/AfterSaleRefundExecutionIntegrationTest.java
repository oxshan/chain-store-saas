package com.chainstore.app.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundSuccessHandler;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.AfterSaleRefundExecutionService;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@TestPropertySource(properties = {"chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AfterSaleRefundExecutionIntegrationTest extends IntegrationTest {

    @MockitoBean PaymentChannel channel;
    @MockitoBean AfterSaleRefundSuccessHandler refundSuccessHandler;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired AfterSaleRefundService registration;
    @Autowired AfterSaleRefundExecutionService execution;
    @Autowired PaymentSettlementService settlement;
    @Autowired RefundQuotaApi quotas;
    @Autowired PlatformTransactionManager transactions;

    private long merchant;
    private long order;
    private long sale;
    private String number;
    private String payNo;

    @BeforeEach
    void register() {
        merchant = ids.nextId();
        order = ids.nextId();
        sale = ids.nextId();
        payNo = "%020d".formatted(ids.nextId());
        MerchantContext.runAs(merchant, () -> {
            PayPayment payment = new PayPayment();
            payment.setPayNo(payNo);
            payment.setPayOrderId(order);
            payment.setChannel(PaymentChannelType.WECHAT_MOCK);
            payment.setScene(PayScene.H5);
            payment.setSubMchid("sub");
            payment.setAmount(100L);
            payment.setPaidAmount(80L);
            payment.setChannelTradeNo("trade-" + payNo);
            payment.setStatus(PaymentStatus.SUCCESS);
            payments.insert(payment);
            number = registration.register(order, sale, 30L);
        });
    }

    @Test
    void timeoutThenMissingNotificationSettlesOnceAndKeepsQuotaUntilConfirmed() {
        when(channel.queryRefund("sub", number))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE))
                .thenReturn(result(ChannelRefundStatus.ABNORMAL), result(ChannelRefundStatus.SUCCESS));
        when(channel.refund(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            RefundCommand command = invocation.getArgument(0);
            assertThat(command.refundNo()).isEqualTo(number);
            assertThat(command.payNo()).isEqualTo(payNo);
            assertThat(command.refundAmount()).isEqualTo(30);
            assertThat(command.totalAmount()).isEqualTo(100);
            throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
        });
        MerchantContext.runAs(merchant, () -> {
            reject(this::execute, PaymentErrorCode.CHANNEL_UNAVAILABLE);
            assertQuota(0, 30);
            assertThat(execute()).isEqualTo(RefundStatus.PROCESSING);
            assertQuota(0, 30);
            assertThat(execution.reconcile(number, order, sale, 30)).isEqualTo(RefundStatus.SUCCESS);
            assertThat(settlement.settleRefundNotification(merchant, result(ChannelRefundStatus.CLOSED))
                    .getProcessResult()).isEqualTo("DUPLICATE_IGNORED");
            assertThat(execute()).isEqualTo(RefundStatus.SUCCESS);
            assertQuota(30, 0);
        });
        verify(channel).refund(any());
    }

    @Test
    @Timeout(25)
    void concurrentMissesAndCallbackBeforeAcceptanceDoNotRestart() throws Exception {
        CyclicBarrier bothQueried = new CyclicBarrier(2);
        when(channel.queryRefund("sub", number)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            bothQueried.await(8, TimeUnit.SECONDS);
            throw new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
        });
        when(channel.refund(any())).thenAnswer(invocation -> {
            assertThat(settlement.settleRefundNotification(merchant, result(ChannelRefundStatus.SUCCESS))
                    .getProcessResult()).isEqualTo("PROCESSED");
            return result(ChannelRefundStatus.PROCESSING);
        });
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> MerchantContext.callAs(merchant, this::execute));
            var second = pool.submit(() -> MerchantContext.callAs(merchant, this::execute));
            assertThat(first.get(10, TimeUnit.SECONDS)).isIn(RefundStatus.PROCESSING, RefundStatus.SUCCESS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isIn(RefundStatus.PROCESSING, RefundStatus.SUCCESS);
        } finally {
            pool.shutdownNow();
        }
        MerchantContext.runAs(merchant, () -> {
            assertThat(execute()).isEqualTo(RefundStatus.SUCCESS);
            assertQuota(30, 0);
        });
        verify(channel).refund(any());
    }

    @Test
    void acceptedNumberCannotBeReplacedOrResubmittedOnMissingQuery() {
        when(channel.queryRefund("sub", number))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenReturn(new ChannelRefund("sub", payNo, number, "wrong", "trade-" + payNo,
                        ChannelRefundStatus.SUCCESS, 30, 100, null), result(ChannelRefundStatus.SUCCESS));
        when(channel.refund(any())).thenReturn(result(ChannelRefundStatus.PROCESSING));
        MerchantContext.runAs(merchant, () -> {
            assertThat(execute()).isEqualTo(RefundStatus.PROCESSING);
            assertThat(execute()).isEqualTo(RefundStatus.PROCESSING);
            reject(this::execute, PaymentErrorCode.REFUND_CONFLICT);
            assertThat(refunds.selectByRefundNo(number).getChannelRefundNo()).isEqualTo("channel-" + number);
            assertQuota(0, 30);
            assertThat(execution.reconcile(number, order, sale, 30)).isEqualTo(RefundStatus.SUCCESS);
            assertQuota(30, 0);
        });
        verify(channel).refund(any());
    }

    @Test
    void queryOnlyNeverSubmitsAndCannotSettleAnotherRegistration() {
        MerchantContext.runAs(merchant, () -> {
            String other = registration.register(order, ids.nextId(), 30L);
            when(channel.queryRefund("sub", number))
                    .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                    .thenReturn(new ChannelRefund("sub", payNo, other, "another", "trade-" + payNo,
                            ChannelRefundStatus.SUCCESS, 30, 100, null), result(ChannelRefundStatus.CLOSED));
            assertThat(execution.reconcile(number, order, sale, 30)).isEqualTo(RefundStatus.PROCESSING);
            reject(this::execute, PaymentErrorCode.REFUND_CONFLICT);
            assertQuota(0, 60);
            assertThat(execution.reconcile(number, order, sale, 30)).isEqualTo(RefundStatus.FAILED);
            assertThat(execute()).isEqualTo(RefundStatus.FAILED);
            assertThat(refunds.selectByRefundNo(other).getStatus()).isEqualTo(RefundStatus.PROCESSING);
            assertQuota(0, 30);
        });
        verify(channel, never()).refund(any());
    }

    @Test
    void tenantAssociationZeroAndCallerTransactionFailBeforeNetwork() {
        MerchantContext.runAs(ids.nextId(), () -> {
            reject(this::execute, PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
            reject(() -> execution.reconcile(number, order, sale, 30), PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
        });
        MerchantContext.runAs(merchant, () -> {
            reject(() -> execution.execute(number, order, sale, 0), PaymentErrorCode.INVALID_REFUND_REQUEST);
            reject(() -> execution.execute(number, order, sale, 31), PaymentErrorCode.REFUND_CONFLICT);
            reject(() -> execution.execute(number, order, ids.nextId(), 30), PaymentErrorCode.REFUND_CONFLICT);
            reject(() -> execution.execute(number, ids.nextId(), sale, 30), PaymentErrorCode.REFUND_CONFLICT);
            assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> execute()))
                    .isInstanceOf(IllegalTransactionStateException.class);
            assertQuota(0, 30);
        });
        verifyNoInteractions(channel);
    }

    private RefundStatus execute() {
        return execution.execute(number, order, sale, 30);
    }

    private ChannelRefund result(ChannelRefundStatus status) {
        return new ChannelRefund("sub", payNo, number, "channel-" + number, "trade-" + payNo, status, 30, 100, null);
    }

    private void reject(Runnable action, PaymentErrorCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }

    private void assertQuota(long refunded, long pending) {
        var quota = quotas.findByPayOrderId(order).orElseThrow();
        assertThat(quota.getRefundedAmount()).isEqualTo(refunded);
        assertThat(quota.getPendingAmount()).isEqualTo(pending);
    }
}
