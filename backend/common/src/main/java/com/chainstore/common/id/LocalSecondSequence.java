package com.chainstore.common.id;

import java.util.Iterator;
import java.util.TreeMap;

/**
 * 进程内的秒级序列，只适用于单实例或测试。
 *
 * <p>每一秒各自计数：号段用完顺延到下一秒时，仍在取上一秒的线程不能把计数清零，否则会发出重复的号。
 */
public class LocalSecondSequence implements SecondSequence {

    /** 只保留最近这么多秒的计数器。 */
    private static final int KEEP = 300;

    private final TreeMap<String, Long> counters = new TreeMap<>();

    @Override
    public synchronized long next(String second) {
        long value = counters.merge(second, 1L, Long::sum);
        if (counters.size() > KEEP) {
            // yyyyMMddHHmmss 的字典序就是时间顺序，删掉最早的
            Iterator<String> it = counters.keySet().iterator();
            it.next();
            it.remove();
        }
        return value;
    }
}
