package com.chainstore.common.id;

import java.time.Clock;

/**
 * 雪花 ID：41 位毫秒时间戳（自 2026-01-01 起，可用约 69 年）+ 10 位节点号 + 12 位毫秒内序列。
 * 生成的 ID 为正数、按时间大致递增，同一节点内严格递增。
 *
 * <p>多实例部署时每个实例必须配置不同的 {@code chainstore.id.worker-id}（0–1023）。
 */
public class SnowflakeIdGenerator {

    /** 2026-01-01T00:00:00+08:00 */
    static final long EPOCH = 1767196800000L;

    private static final int WORKER_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    public static final int MAX_WORKER_ID = (1 << WORKER_BITS) - 1;
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;
    /** 时钟回拨在这个范围内就等待追平，超过则报错。 */
    private static final long MAX_BACKWARD_MS = 2000;

    private final long workerId;
    private final Clock clock;

    private long lastTimestamp = -1;
    private long sequence;

    public SnowflakeIdGenerator(int workerId) {
        this(workerId, Clock.systemUTC());
    }

    SnowflakeIdGenerator(int workerId, Clock clock) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId 必须在 0–" + MAX_WORKER_ID + " 之间: " + workerId);
        }
        this.workerId = workerId;
        this.clock = clock;
    }

    public synchronized long nextId() {
        long now = clock.millis();
        if (now < lastTimestamp) {
            long backward = lastTimestamp - now;
            if (backward > MAX_BACKWARD_MS) {
                throw new IllegalStateException("系统时钟回拨 " + backward + " ms，拒绝生成 ID");
            }
            now = waitUntil(lastTimestamp);
        }
        if (now == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {
                now = waitUntil(lastTimestamp + 1);
            }
        } else {
            sequence = 0;
        }
        lastTimestamp = now;
        return ((now - EPOCH) << (WORKER_BITS + SEQUENCE_BITS)) | (workerId << SEQUENCE_BITS) | sequence;
    }

    private long waitUntil(long target) {
        long now = clock.millis();
        while (now < target) {
            Thread.onSpinWait();
            now = clock.millis();
        }
        return now;
    }
}
