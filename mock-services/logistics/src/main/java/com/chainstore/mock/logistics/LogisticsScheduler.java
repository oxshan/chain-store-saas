package com.chainstore.mock.logistics;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** 定时任务：自动推进到期的运单，推送到期的任务（首次推送和失败重试）。 */
@Component
public class LogisticsScheduler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(LogisticsScheduler.class);

    private final WaybillService waybills;
    private final PushService pushes;
    private final WaybillStore store;
    private final LogisticsProperties properties;
    private final Clock clock;
    private volatile ScheduledExecutorService executor;

    public LogisticsScheduler(WaybillService waybills, PushService pushes, WaybillStore store, LogisticsProperties properties,
            Clock clock) {
        this.waybills = waybills;
        this.pushes = pushes;
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    /** 跑一轮：先推进，再推送。测试里直接调用。 */
    public void tick() {
        try {
            waybills.advanceDue();
        } catch (RuntimeException e) {
            log.error("自动推进失败", e);
        }
        try {
            pushes.dispatchDue();
        } catch (RuntimeException e) {
            log.error("推送失败", e);
        }
    }

    @Override
    public synchronized void start() {
        if (executor != null || !properties.schedulerEnabled()) {
            return;
        }
        // 上次进程退出时正在发送的任务放回待推送
        store.releaseSending(LocalDateTime.now(clock));
        long millis = properties.tick().toMillis();
        executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("logistics-scheduler").daemon(true).factory());
        executor.scheduleWithFixedDelay(this::tick, millis, millis, TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        executor = null;
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }
}
