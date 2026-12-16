package com.chainstore.payment.service.impl;

import com.chainstore.payment.enums.NotifyType;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.mapper.PayNotifyLogMapper;
import com.chainstore.payment.model.PayNotifyLog;
import com.chainstore.payment.service.PaymentNotifyLogService;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentNotifyLogServiceImpl implements PaymentNotifyLogService {

    private final PayNotifyLogMapper notifyLogs;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(
            PaymentChannelType channel,
            NotifyType notifyType,
            String notificationId,
            String bizNo,
            String rawBody,
            boolean signatureValid,
            String processResult,
            String errorMsg,
            int costMs) {
        PayNotifyLog log = new PayNotifyLog();
        log.setChannel(channel);
        log.setNotifyType(notifyType == null ? NotifyType.UNKNOWN : notifyType);
        log.setNotificationId(truncate(notificationId, 64));
        log.setBizNo(truncate(bizNo, 64));
        log.setRawBody(rawBody == null ? "" : rawBody);
        log.setSignatureValid(signatureValid);
        log.setProcessResult(truncate(processResult == null ? "UNKNOWN" : processResult, 64));
        log.setErrorMsg(truncate(errorMsg, 255));
        log.setCostMs(Math.max(0, costMs));
        log.setCreatedAt(LocalDateTime.now(clock));
        notifyLogs.insert(log);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }
}
