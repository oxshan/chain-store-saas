package com.chainstore.payment.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.id.LocalSecondSequence;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PaymentNoGeneratorTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-16T05:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void generates20DigitUniqueSequentialNumbers() {
        PaymentNoGenerator generator = new PaymentNoGenerator(FIXED_CLOCK, new LocalSecondSequence());

        String first = generator.next();
        String second = generator.next();

        assertThat(first).isEqualTo("20261216130000000000").hasSize(20);
        assertThat(second).isEqualTo("20261216130000000001").hasSize(20);
    }

    @Test
    void rollsForwardToNextSecondWhenCurrentSecondIsExhausted() {
        AtomicInteger calls = new AtomicInteger();
        PaymentNoGenerator generator = new PaymentNoGenerator(
                FIXED_CLOCK,
                second -> calls.incrementAndGet() == 1 ? PaymentNoGenerator.MAX_PER_SECOND + 1L : 1L);

        assertThat(generator.next()).isEqualTo("20261216130001000000");
    }

    @Test
    void throwsWhenRollForwardWindowIsExhausted() {
        PaymentNoGenerator generator = new PaymentNoGenerator(
                FIXED_CLOCK, second -> PaymentNoGenerator.MAX_PER_SECOND + 1L);

        assertThatThrownBy(generator::next)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("序列耗尽");
    }
}
