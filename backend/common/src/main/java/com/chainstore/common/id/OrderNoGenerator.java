package com.chainstore.common.id;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * 订单号：18 位数字 = 年月日时分秒（14 位，Asia/Shanghai）+ 4 位序列（0000–9999），不含商户、门店信息（PRD 4.1）。
 * 售后单号等同样格式的 18 位业务单号也用它，传入不同的 {@link SecondSequence}（不同的 Redis key 前缀）即可。
 *
 * <p>同一秒内最多 10000 个；用完后顺延到下一秒继续发号（号里的时间可能比实际时间晚几秒，不影响唯一性）。
 * 唯一性依赖共享的秒级序列；数据库里 {@code order_no} 的唯一索引是最后一道保障。
 */
public class OrderNoGenerator {

    static final int MAX_PER_SECOND = 10_000;
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 顺延的上限，防止序列源异常时死循环。 */
    private static final int MAX_ROLL_FORWARD_SECONDS = 60;

    private final Clock clock;
    private final SecondSequence sequence;

    /**
     * @param clock    带业务时区（Asia/Shanghai）的时钟
     * @param sequence 秒级序列
     */
    public OrderNoGenerator(Clock clock, SecondSequence sequence) {
        this.clock = clock;
        this.sequence = sequence;
    }

    public String next() {
        LocalDateTime time = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i <= MAX_ROLL_FORWARD_SECONDS; i++) {
            String second = SECOND.format(time);
            long seq = sequence.next(second);
            if (seq <= MAX_PER_SECOND) {
                return second + String.format("%04d", seq - 1);
            }
            time = time.plusSeconds(1);
        }
        throw new IllegalStateException("订单号序列耗尽：连续 " + MAX_ROLL_FORWARD_SECONDS + " 秒的号段都已用完");
    }
}
