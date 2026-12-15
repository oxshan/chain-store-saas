package com.chainstore.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SnowflakeIdGeneratorTest {

    /** 可手动拨动的时钟。 */
    static final class ManualClock extends Clock {
        final AtomicLong millis;

        ManualClock(long millis) {
            this.millis = new AtomicLong(millis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }

        @Override
        public long millis() {
            return millis.get();
        }
    }

    @Test
    void epochIsStartOf2026InShanghai() {
        assertThat(Instant.ofEpochMilli(SnowflakeIdGenerator.EPOCH)).isEqualTo(Instant.parse("2025-12-31T16:00:00Z"));
    }

    @Test
    void idsArePositiveAndStrictlyIncreasing() {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1);
        long previous = 0;
        for (int i = 0; i < 20_000; i++) {
            long id = generator.nextId();
            assertThat(id).isGreaterThan(previous);
            previous = id;
        }
    }

    @Test
    void idEncodesTimestampWorkerAndSequence() {
        ManualClock clock = new ManualClock(SnowflakeIdGenerator.EPOCH + 1000);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(5, clock);

        long first = generator.nextId();
        long second = generator.nextId();

        assertThat(first >> 22).isEqualTo(1000);
        assertThat((first >> 12) & 0x3FF).isEqualTo(5);
        assertThat(first & 0xFFF).isZero();
        assertThat(second & 0xFFF).isEqualTo(1);
    }

    @Test
    void sequenceExhaustionWithinOneMillisecondWaitsForNextMillisecond() throws Exception {
        ManualClock clock = new ManualClock(SnowflakeIdGenerator.EPOCH + 1000);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1, clock);
        for (int i = 0; i < 4096; i++) {
            generator.nextId();
        }

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Long> next = executor.submit(generator::nextId);
            Thread.sleep(50);
            assertThat(next.isDone()).as("同一毫秒的 4096 个号用完后必须等待").isFalse();
            clock.millis.incrementAndGet();
            long id = next.get();
            assertThat(id >> 22).isEqualTo(1001);
            assertThat(id & 0xFFF).isZero();
        }
    }

    @Test
    void differentWorkersNeverCollideAtTheSameInstant() {
        ManualClock clock = new ManualClock(SnowflakeIdGenerator.EPOCH + 1);
        assertThat(new SnowflakeIdGenerator(1, clock).nextId()).isNotEqualTo(new SnowflakeIdGenerator(2, clock).nextId());
    }

    @Test
    void largeClockRollbackIsRefused() {
        ManualClock clock = new ManualClock(SnowflakeIdGenerator.EPOCH + 100_000);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1, clock);
        generator.nextId();
        clock.millis.addAndGet(-10_000);

        assertThatThrownBy(generator::nextId).isInstanceOf(IllegalStateException.class).hasMessageContaining("回拨");
    }

    @Test
    void workerIdOutOfRangeIsRejected() {
        assertThatThrownBy(() -> new SnowflakeIdGenerator(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SnowflakeIdGenerator(1024)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new SnowflakeIdGenerator(1023).nextId()).isPositive();
    }

    @Test
    void concurrentCallsProduceUniqueIds() throws Exception {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(3);
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        int threads = 8;
        int perThread = 10_000;
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(executor.submit(() -> {
                    for (int i = 0; i < perThread; i++) {
                        ids.add(generator.nextId());
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(ids).hasSize(threads * perThread);
    }
}
