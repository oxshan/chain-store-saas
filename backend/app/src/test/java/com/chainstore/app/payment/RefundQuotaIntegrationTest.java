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
import com.chainstore.payment.service.PaymentSettlementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

class RefundQuotaIntegrationTest extends IntegrationTest {

    @Autowired RefundQuotaApi quotas;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired PaymentSettlementService settlement;
    @Autowired SnowflakeIdGenerator ids;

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
