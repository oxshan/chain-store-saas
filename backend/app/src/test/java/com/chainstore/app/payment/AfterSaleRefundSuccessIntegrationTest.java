package com.chainstore.app.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.AfterSaleRefundSuccessService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class AfterSaleRefundSuccessIntegrationTest extends IntegrationTest {

    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 12, 17, 10, 0);

    @Autowired SnowflakeIdGenerator ids;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired AfterSaleRefundService registration;
    @Autowired PaymentSettlementService settlement;
    @Autowired AfterSaleRefundSuccessService success;
    @Autowired PlatformTransactionManager transactions;

    private long merchant;
    private long order;
    private long sale;
    private PayPayment original;
    private String number;

    @BeforeEach
    void register() {
        merchant = ids.nextId();
        order = ids.nextId();
        sale = ids.nextId();
        MerchantContext.runAs(merchant, () -> {
            original = payment(order, PaymentStatus.SUCCESS);
            number = registration.register(order, sale, 30L);
        });
    }

    @Test
    void equalPartialRefundsKeepTheirOwnTimesAcrossReplayAndLateFailure() {
        MerchantContext.runAs(merchant, () -> {
            long other = ids.nextId();
            String second = registration.register(order, other, 30L);
            settle(second, ChannelRefundStatus.SUCCESS, FIRST);
            refunds.updateChannelRefundAccepted(refunds.selectByRefundNo(number).getId(), "ch-" + number, FIRST);
            assertThat(success.findRefundedAt(number, order, sale, 30L)).isEmpty();
            assertThat(success.findRefundedAt(second, order, other, 30L)).contains(FIRST);

            settle(number, ChannelRefundStatus.SUCCESS, FIRST.plusMinutes(1));
            settle(number, ChannelRefundStatus.SUCCESS, FIRST.plusMinutes(2));
            settle(number, ChannelRefundStatus.CLOSED, null);
            PayPayment before = payments.selectById(original.getId());
            PayRefund refund = refunds.selectByRefundNo(number);
            assertThat(before.getRefundedAmount()).isEqualTo(60L);
            assertThat(success.findRefundedAt(number, order, sale, 30L)).contains(FIRST.plusMinutes(1));
            assertThat(success.findRefundedAt(second, order, other, 30L)).contains(FIRST);
            assertThat(success.findRefundedAt(second, order, sale, 30L)).isEmpty();
            assertThat(success.findRefundedAt(number, order, other, 30L)).isEmpty();
            assertThat(success.findRefundedAt(number, order, sale, 60L)).isEmpty();
            assertThat(payments.selectById(original.getId())).usingRecursiveComparison().isEqualTo(before);
            assertThat(refunds.selectByRefundNo(number)).usingRecursiveComparison().isEqualTo(refund);

            assertThat(payments.addRefundedAmountCas(original.getId(), 1L, before.getVersion(), FIRST)).isOne();
            assertThat(success.findRefundedAt(number, order, sale, 30L)).isEmpty();
        });
    }

    @Test
    void currentReadsSeeSettlementCommittedAfterCallerSnapshot() {
        MerchantContext.runAs(merchant, () -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertThat(refunds.selectByRefundNo(number).getStatus()).isEqualTo(RefundStatus.PROCESSING);
            assertThat(payments.selectById(original.getId()).getRefundedAmount()).isZero();
            TransactionTemplate independent = new TransactionTemplate(transactions);
            independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            independent.executeWithoutResult(inner -> settle(number, ChannelRefundStatus.SUCCESS, FIRST));
            assertThat(success.findRefundedAt(number, order, sale, 30L)).contains(FIRST);
        }));
    }

    @Test
    void wrongPayMissingRegistrationAndOtherMerchantCannotMatch() {
        MerchantContext.runAs(merchant, () -> {
            settle(number, ChannelRefundStatus.SUCCESS, FIRST);
            long wrong = ids.nextId();
            payment(wrong, PaymentStatus.SUCCESS);
            assertThat(success.findRefundedAt(number, wrong, sale, 30L)).isEmpty();
            assertThat(success.findRefundedAt(number, order, ids.nextId(), 30L)).isEmpty();
        });
        MerchantContext.runAs(ids.nextId(), () -> {
            assertThat(success.findRefundedAt(number, order, sale, 30L)).isEmpty();
            payment(order, PaymentStatus.SUCCESS);
            String another = registration.register(order, sale, 30L);
            assertThat(success.findRefundedAt(number, order, sale, 30L)).isEmpty();
            assertThat(success.findRefundedAt(another, order, sale, 30L)).isEmpty();
        });
        MerchantContext.runAs(merchant, () ->
                assertThat(success.findRefundedAt(number, order, sale, 30L)).contains(FIRST));
    }

    @Test
    void failedRegistrationAndSuccessfulAutomaticRefundOnSamePayRemainExcluded() {
        MerchantContext.runAs(merchant, () -> {
            settle(number, ChannelRefundStatus.CLOSED, null);
            settle(number, ChannelRefundStatus.SUCCESS, FIRST);
            assertThat(refunds.selectByRefundNo(number).getStatus()).isEqualTo(RefundStatus.FAILED);
            PayPayment duplicate = payment(order, PaymentStatus.CLOSED);
            PayRefund automatic = new PayRefund();
            automatic.setRefundNo("%020d".formatted(ids.nextId()));
            automatic.setPaymentId(duplicate.getId());
            automatic.setPayOrderId(order);
            automatic.setRefundType(RefundType.DUPLICATE_PAYMENT);
            automatic.setSubMchid("sub");
            automatic.setStatus(RefundStatus.SUCCESS);
            automatic.setAmount(30L);
            automatic.setRefundedAt(FIRST);
            refunds.insert(automatic);
            assertThat(success.findRefundedAt(automatic.getRefundNo(), order, sale, 30L)).isEmpty();
            assertThat(success.findRefundedAt(number, order, sale, 30L)).isEmpty();
        });
    }

    private PayPayment payment(long payOrderId, PaymentStatus status) {
        PayPayment payment = new PayPayment();
        payment.setPayNo("%020d".formatted(ids.nextId()));
        payment.setPayOrderId(payOrderId);
        payment.setChannel(PaymentChannelType.WECHAT_MOCK);
        payment.setScene(PayScene.H5);
        payment.setSubMchid("sub");
        payment.setAmount(100L);
        payment.setPaidAmount(80L);
        payment.setChannelTradeNo("trade-" + payment.getPayNo());
        payment.setStatus(status);
        payments.insert(payment);
        return payment;
    }

    private void settle(String refundNo, ChannelRefundStatus status, LocalDateTime time) {
        ChannelRefund result = new ChannelRefund("sub", original.getPayNo(), refundNo, "ch-" + refundNo,
                original.getChannelTradeNo(), status, 30, 100, time);
        assertThat(settlement.settleRefundNotification(merchant, result).getErrorMsg()).isNull();
    }
}
