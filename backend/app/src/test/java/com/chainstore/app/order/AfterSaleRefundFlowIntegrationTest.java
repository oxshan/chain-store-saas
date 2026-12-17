package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundCommand;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@TestPropertySource(properties = {"chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"})
class AfterSaleRefundFlowIntegrationTest extends AfterSaleRefundFlowSupport {

    @MockitoBean PaymentChannel channel;

    @Test
    void equalRefundsSettleIndependentlyByCallbackAndReconciliation() throws Exception {
        paid("trade-" + payNo);
        Request first = apply(firstItem);
        Request second = apply(secondItem);
        verifyNoInteractions(channel);
        assertThat(first.number()).isNotEqualTo(second.number());
        assertThat(first.sale()).isNotEqualTo(second.sale());
        assertQuota(0, 100);

        when(channel.refund(any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            RefundCommand command = call.getArgument(0);
            assertThat(command.payNo()).isEqualTo(payNo);
            assertThat(command.subMerchantId()).isEqualTo(sub);
            assertThat(command.refundAmount()).isEqualTo(50);
            assertThat(command.totalAmount()).isEqualTo(100);
            return result(command.refundNo(), ChannelRefundStatus.PROCESSING, null);
        });
        LocalDateTime time = LocalDateTime.of(2026, 12, 17, 10, 0);
        ChannelRefund queried = result(first.number(), ChannelRefundStatus.SUCCESS, time.plusMinutes(1));
        when(channel.queryRefund(sub, first.number()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND)).thenReturn(queried);
        when(channel.queryRefund(sub, second.number()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND));
        submit(first);
        submit(second);
        assertQuota(0, 100);

        // 后申请的先收到回调，第一笔仍在途，不能借用同额成功记录。
        var notification = notification(result(second.number(), ChannelRefundStatus.SUCCESS, time));
        callback(notification);
        assertQuota(50, 50);
        assertThat(evidence(second)).contains(time);
        assertThat(evidence(first)).isEmpty();
        assertThat(evidence(new Request(first.sale(), second.number(), second.amount()))).isEmpty();
        MerchantContext.runAs(ids.nextId(), () -> {
            assertThat(success.findRefundedAt(second.number(), pay, second.sale(), second.amount())).isEmpty();
            assertThat(quotas.findByPayOrderId(pay)).isEmpty();
        });

        reconcile(first);
        assertThat(evidence(first)).contains(queried.refundedAt());
        assertQuota(100, 0);
        reconcile(first);
        callback(notification);
        callback(notification(queried));
        callback(notification(result(second.number(), ChannelRefundStatus.CLOSED, null)));
        assertQuota(100, 0);
        assertThat(evidence(first)).contains(queried.refundedAt());
        assertThat(evidence(second)).contains(time);
    }

    private ChannelRefund result(String number, ChannelRefundStatus status, LocalDateTime time) {
        return new ChannelRefund(sub, payNo, number, "channel-" + number, "trade-" + payNo, status, 50, 100, time);
    }

    private NotificationRequest notification(ChannelRefund refund) {
        String id = Long.toString(ids.nextId());
        var request = new NotificationRequest("serial", "1", "nonce", id, "{\"id\":\"" + id + "\"}");
        when(channel.parseNotification(request)).thenReturn(
                new ChannelNotification(id, ChannelNotification.Type.REFUND, null, refund));
        return request;
    }
}
