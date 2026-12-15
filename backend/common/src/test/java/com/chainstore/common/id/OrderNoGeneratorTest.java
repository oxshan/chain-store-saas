package com.chainstore.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class OrderNoGeneratorTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    /** 北京时间 2026-12-15 16:30:05 */
    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-15T08:30:05.900Z"), SHANGHAI);

    @Test
    void orderNoIs18DigitsOfShanghaiTimePlusSequence() {
        OrderNoGenerator generator = new OrderNoGenerator(FIXED, new LocalSecondSequence());

        assertThat(generator.next()).isEqualTo("202612151630050000");
        assertThat(generator.next()).isEqualTo("202612151630050001");
    }

    @Test
    void every18DigitNumberMatchesTheFormat() {
        OrderNoGenerator generator = new OrderNoGenerator(Clock.system(SHANGHAI), new LocalSecondSequence());
        for (int i = 0; i < 500; i++) {
            assertThat(generator.next()).matches("\\d{18}");
        }
    }

    @Test
    void lastSequenceOfTheSecondIs9999ThenRollsIntoNextSecond() {
        OrderNoGenerator generator = new OrderNoGenerator(FIXED, new LocalSecondSequence());
        String last = null;
        for (int i = 0; i < 10_000; i++) {
            last = generator.next();
        }

        assertThat(last).isEqualTo("202612151630059999");
        assertThat(generator.next()).isEqualTo("202612151630060000");
    }

    @Test
    void rollForwardCrossesMinuteBoundary() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-31T15:59:59Z"), SHANGHAI); // 北京时间 23:59:59
        SecondSequence firstSecondFull = second -> second.endsWith("235959") ? 10_001 : 1;

        assertThat(new OrderNoGenerator(clock, firstSecondFull).next()).isEqualTo("202701010000000000");
    }

    @Test
    void failsInsteadOfLoopingForeverWhenSequenceSourceIsBroken() {
        OrderNoGenerator generator = new OrderNoGenerator(FIXED, second -> Long.MAX_VALUE);

        assertThatThrownBy(generator::next).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void generatorsSharingOneSequenceNeverCollide() throws Exception {
        // 模拟多个实例共用同一个（Redis）序列
        SecondSequence shared = new LocalSecondSequence();
        Set<String> seen = ConcurrentHashMap.newKeySet();
        int threads = 8;
        int perThread = 3_000;
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                OrderNoGenerator generator = new OrderNoGenerator(FIXED, shared);
                futures.add(executor.submit(() -> {
                    for (int i = 0; i < perThread; i++) {
                        seen.add(generator.next());
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(seen).hasSize(threads * perThread).allMatch(no -> no.matches("\\d{18}"));
    }
}
