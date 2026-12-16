package com.chainstore.payment.config;

import com.chainstore.common.id.SecondSequence;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * 20 位支付单号 / 退款单号生成器：{@code yyyyMMddHHmmss}（14 位，Asia/Shanghai）+ 6 位秒级原子序列（000000–999999）。
 */
public class PaymentNoGenerator {

    static final int MAX_PER_SECOND = 1_000_000;
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final int MAX_ROLL_FORWARD_SECONDS = 60;

    private final Clock clock;
    private final SecondSequence sequence;

    public PaymentNoGenerator(Clock clock, SecondSequence sequence) {
        this.clock = clock;
        this.sequence = sequence;
    }

    public String next() {
        LocalDateTime time = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i <= MAX_ROLL_FORWARD_SECONDS; i++) {
            String second = SECOND.format(time);
            long seq = sequence.next(second);
            if (seq <= MAX_PER_SECOND) {
                return second + String.format("%06d", seq - 1);
            }
            time = time.plusSeconds(1);
        }
        throw new IllegalStateException("支付单号序列耗尽：连续 " + MAX_ROLL_FORWARD_SECONDS + " 秒的号段都已用完");
    }
}
