package com.chainstore.platform.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 套餐到期的每日任务（issue #1）：每天 00:05 把到期商户置为停用，另外应用启动一分钟后补跑一次。
 * 到期当天任务执行前的空档由访问时的实时校验覆盖（{@link MerchantAccessInterceptor}）。
 */
@Component
@ConditionalOnProperty(name = "chainstore.platform.plan-expiry-job.enabled", havingValue = "true", matchIfMissing = true)
class PlanExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(PlanExpiryJob.class);
    private final MerchantService merchants;

    PlanExpiryJob(MerchantService merchants) {
        this.merchants = merchants;
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "${chainstore.time-zone:Asia/Shanghai}")
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT24H")
    void run() {
        try {
            int suspended = merchants.suspendExpired();
            if (suspended > 0) {
                log.info("套餐到期：已停用 {} 个商户", suspended);
            }
        } catch (RuntimeException e) {
            log.error("处理套餐到期失败", e);
        }
    }
}
