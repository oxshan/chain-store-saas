package com.chainstore.app.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.api.dto.RefundQuotaDTO;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

class RefundQuotaIntegrationTest extends IntegrationTest {

    @Autowired RefundQuotaApi quotas;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired PaymentSettlementService settlement;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired AfterSaleRefundService registration;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void invalidOrUncertainNotificationsKeepRegisteredQuotaUntilConfirmed() {
        long merchant = ids.nextId();
        MerchantContext.runAs(merchant, () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 80L, 100L);
            String number = registration.register(paid.getPayOrderId(), ids.nextId(), 30L);
            PayRefund pending = refunds.selectByRefundNo(number);
            String sub = paid.getSubMchid();
            String payNo = paid.getPayNo();
            String other = payment(ids.nextId(), PaymentStatus.SUCCESS, 80L, 100L).getPayNo();
            for (ChannelRefundStatus status : List.of(ChannelRefundStatus.SUCCESS, ChannelRefundStatus.CLOSED)) {
                for (ChannelRefund invalid : List.of(
                        new ChannelRefund("other", payNo, number, null, null, status, 30, 100, null),
                        new ChannelRefund(sub, other, number, null, null, status, 30, 100, null),
                        new ChannelRefund(sub, payNo, number + " ", null, null, status, 30, 100, null),
                        new ChannelRefund(sub, payNo, number, null, null, status, 31, 100, null),
                        new ChannelRefund(sub, payNo, number, null, null, status, 30, 80, null))) {
                    assertThat(settlement.settleRefundNotification(merchant, invalid).getProcessResult())
                            .isEqualTo("FAILED");
                    assertThat(refunds.selectByRefundNo(number)).usingRecursiveComparison().isEqualTo(pending);
                    assertQuota(paid, 0, 30, 50);
                }
            }
            MerchantContext.runAs(ids.nextId(), () -> {
                ChannelRefund valid = new ChannelRefund(sub, payNo, number, null, null,
                        ChannelRefundStatus.SUCCESS, 30, 100, null);
                assertThat(settlement.settleRefundNotification(merchant, valid).getProcessResult()).isEqualTo("FAILED");
                assertThat(notifyRefund(paid, pending, ChannelRefundStatus.SUCCESS)).isEqualTo("FAILED");
            });
            assertThat(notifyRefund(paid, pending, ChannelRefundStatus.ABNORMAL)).isEqualTo("DUPLICATE_IGNORED");
            assertThat(notifyRefund(paid, pending, ChannelRefundStatus.PROCESSING)).isEqualTo("DUPLICATE_IGNORED");
            assertThat(refunds.selectByRefundNo(number)).usingRecursiveComparison().isEqualTo(pending);
            assertQuota(paid, 0, 30, 50);
            assertThat(notifyRefund(paid, pending, ChannelRefundStatus.SUCCESS)).isEqualTo("PROCESSED");
            assertThat(notifyRefund(paid, pending, ChannelRefundStatus.CLOSED)).isEqualTo("DUPLICATE_IGNORED");
            assertQuota(paid, 30, 0, 50);
        });
    }

    @Test
    void registrationIsTenantScopedAndBoundToOneOrderAndAmount() {
        MerchantContext.runAs(ids.nextId(), () -> {
            long sale = ids.nextId();
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 80L, 100L);
            String number = registration.register(paid.getPayOrderId(), sale, 80L);
            PayRefund saved = refunds.selectByRefundNo(number);
            assertThat(number).matches("[0-9]{20}");
            assertThat(saved.getAfterSaleId()).isEqualTo(sale);
            assertThat(saved.getSubMchid()).isEqualTo(paid.getSubMchid());
            assertThat(saved.getPaymentId()).isEqualTo(paid.getId());
            assertThat(saved.getStatus()).isEqualTo(RefundStatus.PROCESSING);
            assertQuota(paid, 0, 80, 0);
            reject(paid, sale, 79, PaymentErrorCode.REFUND_CONFLICT);
            reject(paid, ids.nextId(), 1, PaymentErrorCode.REFUND_QUOTA_EXCEEDED);
            reject(payment(ids.nextId(), PaymentStatus.SUCCESS, 90L), sale, 80, PaymentErrorCode.REFUND_CONFLICT);
            MerchantContext.runAs(ids.nextId(), () -> {
                reject(paid, sale, 80, PaymentErrorCode.PAYMENT_NOT_FOUND);
                assertThat(refunds.selectByRefundNo(number)).isNull();
                payment(paid.getPayOrderId(), PaymentStatus.CREATED, null);
                reject(paid, sale, 80, PaymentErrorCode.PAYMENT_NOT_FOUND);
                PayPayment other = payment(paid.getPayOrderId(), PaymentStatus.SUCCESS, 50L);
                assertThat(registration.register(other.getPayOrderId(), sale, 40L)).isNotEqualTo(number);
                assertQuota(other, 0, 40, 10);
            });
            assertQuota(paid, 0, 80, 0);
        });
    }

    @Test
    void terminalReplaysNeverRestartAndRollbackRestoresQuota() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 100L);
            long sale = ids.nextId();
            String discarded = new TransactionTemplate(transactions).execute(transaction -> {
                String number = registration.register(paid.getPayOrderId(), sale, 100L);
                assertQuota(paid, 0, 100, 0);
                transaction.setRollbackOnly();
                return number;
            });
            assertThat(refunds.selectByRefundNo(discarded)).isNull();
            assertQuota(paid, 0, 0, 100);
            String failed = registration.register(paid.getPayOrderId(), sale, 100L);
            assertThat(notifyRefund(paid, refunds.selectByRefundNo(failed), ChannelRefundStatus.CLOSED))
                    .isEqualTo("PROCESSED");
            assertThat(registration.register(paid.getPayOrderId(), sale, 100L)).isEqualTo(failed);
            assertThat(refunds.selectByRefundNo(failed).getStatus()).isEqualTo(RefundStatus.FAILED);
            assertQuota(paid, 0, 0, 100);
            long next = ids.nextId();
            String success = registration.register(paid.getPayOrderId(), next, 100L);
            assertThat(notifyRefund(paid, refunds.selectByRefundNo(success), ChannelRefundStatus.SUCCESS))
                    .isEqualTo("PROCESSED");
            assertThat(registration.register(paid.getPayOrderId(), next, 100L)).isEqualTo(success);
            assertQuota(paid, 100, 0, 0);
        });
    }

    @Test
    void oldSnapshotCannotHideCommittedSettlementOrReservation() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 100L);
            TransactionTemplate outer = new TransactionTemplate(transactions);
            outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            TransactionTemplate writer = new TransactionTemplate(transactions);
            writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            long sale = ids.nextId();
            outer.executeWithoutResult(transaction -> {
                assertQuota(paid, 0, 0, 100);
                String pending = writer.execute(inner -> {
                    String success = registration.register(paid.getPayOrderId(), ids.nextId(), 40L);
                    assertThat(notifyRefund(paid, refunds.selectByRefundNo(success), ChannelRefundStatus.SUCCESS))
                            .isEqualTo("PROCESSED");
                    return registration.register(paid.getPayOrderId(), sale, 30L);
                });
                assertThat(registration.register(paid.getPayOrderId(), sale, 30L)).isEqualTo(pending);
                reject(paid, ids.nextId(), 31, PaymentErrorCode.REFUND_QUOTA_EXCEEDED);
                transaction.setRollbackOnly();
            });
            registration.register(paid.getPayOrderId(), ids.nextId(), 30L);
            assertQuota(paid, 40, 60, 0);
        });
    }

    @Test
    void settlementUsesCurrentVersionAfterAnotherRefundSettlesOutsideSnapshot() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 100L);
            PayRefund first = refunds.selectByRefundNo(registration.register(paid.getPayOrderId(), ids.nextId(), 40L));
            PayRefund second = refunds.selectByRefundNo(registration.register(paid.getPayOrderId(), ids.nextId(), 60L));
            TransactionTemplate outer = new TransactionTemplate(transactions);
            outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            TransactionTemplate writer = new TransactionTemplate(transactions);
            writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            outer.executeWithoutResult(transaction -> {
                assertQuota(paid, 0, 100, 0);
                writer.executeWithoutResult(inner ->
                        assertThat(notifyRefund(paid, first, ChannelRefundStatus.SUCCESS)).isEqualTo("PROCESSED"));
                assertThat(notifyRefund(paid, second, ChannelRefundStatus.SUCCESS)).isEqualTo("PROCESSED");
            });
            assertQuota(paid, 100, 0, 0);
        });
    }

    @Test
    void settlementSeesRegistrationCommittedAfterSnapshotAndKeepsClosedTerminal() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 100L);
            TransactionTemplate outer = new TransactionTemplate(transactions);
            outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            TransactionTemplate writer = new TransactionTemplate(transactions);
            writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            outer.executeWithoutResult(transaction -> {
                assertQuota(paid, 0, 0, 100);
                PayRefund pending = writer.execute(inner -> refunds.selectByRefundNo(
                        registration.register(paid.getPayOrderId(), ids.nextId(), 40L)));
                assertThat(notifyRefund(paid, pending, ChannelRefundStatus.CLOSED)).isEqualTo("PROCESSED");
                assertThat(notifyRefund(paid, pending, ChannelRefundStatus.SUCCESS)).isEqualTo("DUPLICATE_IGNORED");
                assertThat(refunds.selectByRefundNo(pending.getRefundNo()).getStatus()).isEqualTo(RefundStatus.FAILED);
            });
            assertQuota(paid, 0, 0, 100);
        });
    }

    @Test
    @Timeout(40)
    void simultaneousSuccessNotificationsCreditOnce() throws Exception {
        long merchant = ids.nextId();
        PayPayment paid = MerchantContext.callAs(merchant, () -> payment(ids.nextId(), PaymentStatus.SUCCESS, 100L));
        long sale = ids.nextId();
        PayRefund pending = MerchantContext.callAs(merchant, () ->
                refunds.selectByRefundNo(registration.register(paid.getPayOrderId(), sale, 40L)));
        assertThat(race(merchant, sale, sale, ignored -> notifyRefund(paid, pending, ChannelRefundStatus.SUCCESS)))
                .containsExactlyInAnyOrder("PROCESSED", "DUPLICATE_IGNORED");
        MerchantContext.runAs(merchant, () -> assertQuota(paid, 40, 0, 60));
    }

    @Test
    @Timeout(40)
    void concurrentReplaysShareOneNumberAndDifferentSalesCompeteForLastCent() throws Exception {
        long merchant = ids.nextId();
        PayPayment paid = MerchantContext.callAs(merchant, () -> payment(ids.nextId(), PaymentStatus.SUCCESS, 2L));
        long sale = ids.nextId();
        LongFunction<String> register = saleId -> registration.register(paid.getPayOrderId(), saleId, 1L);
        List<String> numbers = race(merchant, sale, sale, register);
        assertThat(numbers.getFirst()).matches("[0-9]{20}").isEqualTo(numbers.getLast());
        MerchantContext.runAs(merchant, () -> assertQuota(paid, 0, 1, 1));
        assertThat(race(merchant, ids.nextId(), ids.nextId(), register)).containsOnlyOnce("rejected");
        MerchantContext.runAs(merchant, () -> assertQuota(paid, 0, 2, 0));
    }

    private List<String> race(long merchant, long first, long second, LongFunction<String> action) throws Exception {
        var workers = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var results = List.of(first, second).stream().map(sale -> workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    return MerchantContext.callAs(merchant, () -> action.apply(sale));
                } catch (BizException error) {
                    assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.REFUND_QUOTA_EXCEEDED);
                    return "rejected";
                }
            })).toList();
            return List.of(results.getFirst().get(10, TimeUnit.SECONDS), results.getLast().get(10, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
            workers.awaitTermination(3, TimeUnit.SECONDS);
        }
    }

    private void reject(PayPayment paid, long sale, long amount, PaymentErrorCode expected) {
        assertThatThrownBy(() -> registration.register(paid.getPayOrderId(), sale, amount))
                .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.errorCode()).isEqualTo(expected));
    }

    @Test
    void successMovesPendingToRefundedOnceAndFailureReleasesReservation() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 100L);
            assertQuota(paid, 0, 0, 100);
            PayRefund first = refund(paid, RefundType.AFTER_SALE, 30);
            PayRefund second = refund(paid, RefundType.AFTER_SALE, 20);
            assertQuota(paid, 0, 50, 50);
            assertThat(notifyRefund(paid, first, ChannelRefundStatus.SUCCESS)).isEqualTo("PROCESSED");
            assertQuota(paid, 30, 20, 50);
            assertThat(notifyRefund(paid, first, ChannelRefundStatus.SUCCESS)).isEqualTo("DUPLICATE_IGNORED");
            assertThat(notifyRefund(paid, first, ChannelRefundStatus.CLOSED)).isEqualTo("DUPLICATE_IGNORED");
            assertQuota(paid, 30, 20, 50);
            assertThat(notifyRefund(paid, second, ChannelRefundStatus.CLOSED)).isEqualTo("PROCESSED");
            assertQuota(paid, 30, 0, 70);
            refund(paid, RefundType.AFTER_SALE, 70);
            assertQuota(paid, 30, 70, 0);
        });
    }

    @Test
    void isolatesBothSidesOfJoinEvenForSameOrderAndForeignPaymentReference() {
        long orderId = ids.nextId();
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(orderId, PaymentStatus.SUCCESS, 100L);
            refund(paid, RefundType.AFTER_SALE, 10);
            MerchantContext.runAs(ids.nextId(), () -> {
                assertThat(quotas.findByPayOrderId(orderId)).isEmpty();
                PayPayment other = payment(orderId, PaymentStatus.SUCCESS, 200L);
                refund(other, RefundType.AFTER_SALE, 25);
                refund(paid, RefundType.AFTER_SALE, 55);
                assertQuota(other, 0, 25, 175);
            });
            assertQuota(paid, 0, 10, 90);
        });
    }

    @Test
    @Transactional
    void ignoresClosedAttemptsAndTheirAutomaticRefunds() {
        MerchantContext.runAs(ids.nextId(), () -> {
            long orderId = ids.nextId();
            assertThat(quotas.findByPayOrderId(orderId)).isEmpty();
            payment(orderId, PaymentStatus.CREATED, null);
            assertThat(quotas.findByPayOrderId(orderId)).isEmpty();
            PayPayment canceled = payment(orderId, PaymentStatus.CLOSED, 100L);
            refund(canceled, RefundType.CANCELED_RACE, 100);
            assertThat(quotas.findByPayOrderId(orderId)).isEmpty();
            PayPayment paid = payment(orderId, PaymentStatus.SUCCESS, 100L);
            PayPayment duplicate = payment(orderId, PaymentStatus.CLOSED, 100L);
            PayRefund automatic = refund(duplicate, RefundType.DUPLICATE_PAYMENT, 100);
            assertQuota(paid, 0, 0, 100);
            assertThat(notifyRefund(duplicate, automatic, ChannelRefundStatus.SUCCESS)).isEqualTo("PROCESSED");
            assertQuota(paid, 0, 0, 100);
        });
    }

    @Test
    void usesActualPaidAmountAndOnlyAfterSaleReservations() {
        MerchantContext.runAs(ids.nextId(), () -> {
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, 80L, 100L);
            refund(paid, RefundType.AFTER_SALE, 10);
            refund(paid, RefundType.DUPLICATE_PAYMENT, 20);
            refund(paid, RefundType.CANCELED_RACE, 30);
            assertQuota(paid, 0, 10, 70);
        });
    }

    @Test
    void handlesZeroAndRejectsAggregateBeyondLongRange() {
        MerchantContext.runAs(ids.nextId(), () -> {
            assertQuota(payment(ids.nextId(), PaymentStatus.SUCCESS, 0L), 0, 0, 0);
            PayPayment paid = payment(ids.nextId(), PaymentStatus.SUCCESS, Long.MAX_VALUE);
            refund(paid, RefundType.AFTER_SALE, Long.MAX_VALUE);
            assertQuota(paid, 0, Long.MAX_VALUE, 0);
            refund(paid, RefundType.AFTER_SALE, 1);
            assertThatThrownBy(() -> quotas.findByPayOrderId(paid.getPayOrderId()))
                    .isInstanceOfSatisfying(BizException.class, error ->
                            assertThat(error.errorCode()).isEqualTo(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH));
        });
    }

    private void assertQuota(PayPayment paid, long refunded, long pending, long remaining) {
        assertThat(quotas.findByPayOrderId(paid.getPayOrderId())).contains(new RefundQuotaDTO(
                paid.getPayOrderId(), paid.getId(), paid.getPaidAmount(), refunded, pending, remaining));
    }

    private String notifyRefund(PayPayment paid, PayRefund refund, ChannelRefundStatus status) {
        ChannelRefund notification = new ChannelRefund(paid.getSubMchid(), paid.getPayNo(), refund.getRefundNo(),
                "channel-" + refund.getRefundNo(), null, status, refund.getAmount(), paid.getAmount(), null);
        return settlement.settleRefundNotification(MerchantContext.require(), notification).getProcessResult();
    }

    private PayPayment payment(long orderId, PaymentStatus status, Long paidAmount) {
        return payment(orderId, status, paidAmount, paidAmount == null ? 100L : paidAmount);
    }

    private PayPayment payment(long orderId, PaymentStatus status, Long paidAmount, long amount) {
        PayPayment payment = new PayPayment();
        payment.setPayNo("%020d".formatted(ids.nextId()));
        payment.setPayOrderId(orderId);
        payment.setChannel(PaymentChannelType.WECHAT_MOCK);
        payment.setScene(PayScene.H5);
        payment.setSubMchid("quota-test");
        payment.setAmount(amount);
        payment.setPaidAmount(paidAmount);
        payment.setStatus(status);
        payments.insert(payment);
        return payment;
    }

    private PayRefund refund(PayPayment paid, RefundType type, long amount) {
        PayRefund refund = new PayRefund();
        refund.setRefundNo("%020d".formatted(ids.nextId()));
        refund.setPaymentId(paid.getId());
        refund.setPayOrderId(paid.getPayOrderId());
        refund.setSubMchid(paid.getSubMchid());
        refund.setAfterSaleId(type == RefundType.AFTER_SALE ? ids.nextId() : null);
        refund.setRefundType(type);
        refund.setStatus(RefundStatus.PROCESSING);
        refund.setAmount(amount);
        refunds.insert(refund);
        return refund;
    }
}
