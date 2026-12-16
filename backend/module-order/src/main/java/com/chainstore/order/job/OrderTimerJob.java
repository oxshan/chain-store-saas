package com.chainstore.order.job;

import com.chainstore.order.service.OrderTimerScanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 订单定时兜底扫描任务（超时取消、自动确认收货、售后期到期完结、超期未自提标记）。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "chainstore.order.timer.enabled", havingValue = "true", matchIfMissing = true)
public class OrderTimerJob {

    private final OrderTimerScanService orderTimerScanService;

    @Scheduled(fixedDelayString = "${chainstore.order.timer.fixed-delay-ms:60000}")
    public void scan() {
        try {
            orderTimerScanService.runAllScans();
        } catch (RuntimeException e) {
            log.error("order.timer.job_error err={}", e.getMessage(), e);
        }
    }
}
