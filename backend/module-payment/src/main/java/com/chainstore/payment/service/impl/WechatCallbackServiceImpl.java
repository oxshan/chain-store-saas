package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundSuccessHandler;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.bo.CallbackOutcomeBO;
import com.chainstore.payment.bo.SettlementOutcomeBO;
import com.chainstore.payment.enums.NotifyType;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.PaymentNotifyLogService;
import com.chainstore.payment.service.PaymentSettlementService;
import com.chainstore.payment.service.WechatCallbackService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class WechatCallbackServiceImpl implements WechatCallbackService {

    private final ObjectProvider<PaymentChannel> paymentChannelProvider;
    private final WechatPayProperties wechatPayProperties;
    private final PayPaymentMapper payments;
    private final PayRefundMapper refunds;
    private final PaymentSettlementService settlementService;
    private final PaymentNotifyLogService notifyLogService;
    private final ObjectProvider<AfterSaleRefundSuccessHandler> afterSaleRefundSuccessHandlerProvider;

    @Override
    public CallbackOutcomeBO handleNotification(NotificationRequest request) {
        long startNanos = System.nanoTime();
        PaymentChannelType channelType = wechatPayProperties.mockSubMerchant()
                ? PaymentChannelType.WECHAT_MOCK
                : PaymentChannelType.WECHAT_PARTNER;
        String rawBody = request == null || request.body() == null ? "" : request.body();

        PaymentChannel channel = paymentChannelProvider.getIfAvailable();
        if (channel == null) {
            notifyLogService.record(channelType, NotifyType.UNKNOWN, null, null, rawBody,
                    false, "FAILED", "支付渠道未配置", elapsedMs(startNanos));
            return CallbackOutcomeBO.serverError("处理失败");
        }

        ChannelNotification notification;
        try {
            notification = channel.parseNotification(request);
        } catch (BizException e) {
            if (e.errorCode() == PaymentErrorCode.NOTIFICATION_INVALID) {
                int costMs = elapsedMs(startNanos);
                notifyLogService.record(channelType, NotifyType.UNKNOWN, null, null, rawBody,
                        false, "INVALID_SIGNATURE", e.getMessage(), costMs);
                log.warn("payment.callback.invalid_signature costMs={} err={}", costMs, e.getMessage());
                return CallbackOutcomeBO.badRequest("验签失败");
            }
            int costMs = elapsedMs(startNanos);
            notifyLogService.record(channelType, NotifyType.UNKNOWN, null, null, rawBody,
                    false, "FAILED", e.getMessage(), costMs);
            log.error("payment.callback.parse_error costMs={} err={}", costMs, e.getMessage(), e);
            return CallbackOutcomeBO.serverError("处理失败");
        } catch (RuntimeException e) {
            int costMs = elapsedMs(startNanos);
            notifyLogService.record(channelType, NotifyType.UNKNOWN, null, null, rawBody,
                    false, "FAILED", e.getMessage(), costMs);
            log.error("payment.callback.parse_unexpected costMs={} err={}", costMs, e.getMessage(), e);
            return CallbackOutcomeBO.serverError("处理失败");
        }

        NotifyType notifyType = notification.type() == ChannelNotification.Type.PAYMENT
                ? NotifyType.PAYMENT
                : notification.type() == ChannelNotification.Type.REFUND ? NotifyType.REFUND : NotifyType.UNKNOWN;
        String notificationId = notification.notificationId();
        String bizNo = resolveBizNo(notification);

        try {
            SettlementOutcomeBO outcome = switch (notification.type()) {
                case PAYMENT -> handlePaymentNotification(notification.order());
                case REFUND -> handleRefundNotification(notification.refund());
            };
            int costMs = elapsedMs(startNanos);
            notifyLogService.record(channelType, notifyType, notificationId, bizNo, rawBody,
                    true, outcome.getProcessResult(), outcome.getErrorMsg(), costMs);
            log.info("payment.callback.done type={} notificationId={} bizNo={} result={} costMs={}",
                    notifyType, notificationId, bizNo, outcome.getProcessResult(), costMs);
            return CallbackOutcomeBO.ok();
        } catch (RuntimeException e) {
            int costMs = elapsedMs(startNanos);
            notifyLogService.record(channelType, notifyType, notificationId, bizNo, rawBody,
                    true, "FAILED", e.getMessage(), costMs);
            log.error("payment.callback.failed type={} notificationId={} bizNo={} costMs={} err={}",
                    notifyType, notificationId, bizNo, costMs, e.getMessage(), e);
            return CallbackOutcomeBO.serverError("处理失败");
        }
    }

    private SettlementOutcomeBO handlePaymentNotification(ChannelOrder order) {
        if (order == null || order.payNo() == null) {
            return SettlementOutcomeBO.failed("回调报文缺少支付单号");
        }
        PayPayment lookup = payments.selectMerchantLookupByPayNo(order.payNo());
        if (lookup == null) {
            return SettlementOutcomeBO.failed("支付单不存在");
        }
        return settlementService.settlePaidPayment(lookup.getMerchantId(), order);
    }

    private SettlementOutcomeBO handleRefundNotification(ChannelRefund refund) {
        if (refund == null || refund.refundNo() == null) {
            return SettlementOutcomeBO.failed("回调报文缺少退款单号");
        }
        PayRefund lookup = refunds.selectMerchantLookupByRefundNo(refund.refundNo());
        if (lookup == null) {
            return SettlementOutcomeBO.failed("退款单不存在");
        }
        long merchantId = lookup.getMerchantId();
        SettlementOutcomeBO outcome = settlementService.settleRefundNotification(merchantId, refund);
        if (outcome.getErrorMsg() != null) {
            return outcome;
        }
        if (refund.status() == ChannelRefundStatus.SUCCESS && notifyAfterSaleSuccess(merchantId, refund.refundNo())
                && "DUPLICATE_IGNORED".equals(outcome.getProcessResult())) {
            return SettlementOutcomeBO.of("PROCESSED");
        }
        return outcome;
    }

    private boolean notifyAfterSaleSuccess(long merchantId, String refundNo) {
        AfterSaleRefundSuccessHandler handler = afterSaleRefundSuccessHandlerProvider.getIfAvailable();
        if (handler == null) {
            return false;
        }
        return MerchantContext.callAs(merchantId, () -> {
            PayRefund latest = refunds.selectByRefundNo(refundNo);
            if (latest == null || latest.getRefundType() != RefundType.AFTER_SALE
                    || latest.getStatus() != RefundStatus.SUCCESS || latest.getAfterSaleId() == null) {
                return false;
            }
            return handler.onRefundSucceeded(
                    latest.getPayOrderId(), latest.getAfterSaleId(), latest.getRefundNo(), latest.getAmount());
        });
    }

    private static String resolveBizNo(ChannelNotification notification) {
        if (notification.type() == ChannelNotification.Type.PAYMENT && notification.order() != null) {
            return notification.order().payNo();
        }
        if (notification.type() == ChannelNotification.Type.REFUND && notification.refund() != null) {
            return notification.refund().refundNo();
        }
        return null;
    }

    private static int elapsedMs(long startNanos) {
        long ms = (System.nanoTime() - startNanos) / 1_000_000L;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, ms));
    }
}
