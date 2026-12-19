package com.chainstore.mock.wechatpay.job;

import com.chainstore.mock.wechatpay.service.NotificationService;
import com.chainstore.mock.wechatpay.service.PayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 后台任务：每 500 毫秒完成到时间的退款、推送到时间的回调。测试里用 {@code mock-wechatpay.callback.scheduler-enabled=false} 关掉，手动触发。 */
@Component
@ConditionalOnProperty(name = "mock-wechatpay.callback.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class BackgroundJobs {

    private static final Logger log = LoggerFactory.getLogger(BackgroundJobs.class);

    private final PayService payService;
    private final NotificationService notifications;

    public BackgroundJobs(PayService payService, NotificationService notifications) {
        this.payService = payService;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelay = 500)
    public void run() {
        try {
            payService.settleRefunds();
            notifications.deliverDue();
        } catch (RuntimeException e) {
            // 例如数据库暂时连不上：记下来，下一轮再试
            log.warn("后台任务执行失败：{}", e.toString());
        }
    }
}
