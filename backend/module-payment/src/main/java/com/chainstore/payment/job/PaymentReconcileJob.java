package com.chainstore.payment.job;

import com.chainstore.payment.service.PaymentReconcileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 定时查单补偿任务（防微信支付异步回调丢包）。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.payment.reconcile.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentReconcileJob {

    private final PaymentReconcileService reconcileService;

    @Scheduled(fixedDelayString = "${chainstore.payment.reconcile.interval-ms:30000}")
    public void reconcile() {
        try {
            reconcileService.reconcilePendingPayments();
        } catch (RuntimeException e) {
            log.error("payment.reconcile.job_error err={}", e.getMessage(), e);
        }
    }
}
