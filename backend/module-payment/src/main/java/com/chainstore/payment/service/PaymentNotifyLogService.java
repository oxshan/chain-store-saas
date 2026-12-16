package com.chainstore.payment.service;

import com.chainstore.payment.enums.NotifyType;
import com.chainstore.payment.enums.PaymentChannelType;

/** 支付回调日志持久化（独立新事务，确保业务回滚或验签失败时仍落库留痕）。 */
public interface PaymentNotifyLogService {

    void record(
            PaymentChannelType channel,
            NotifyType notifyType,
            String notificationId,
            String bizNo,
            String rawBody,
            boolean signatureValid,
            String processResult,
            String errorMsg,
            int costMs);
}
