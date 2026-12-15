package com.chainstore.store.api.dto;

import java.time.LocalTime;
import java.util.Objects;

/**
 * 某个星期几的营业时间（{@code store_location.business_hours} 的一项）。
 *
 * @param weekday 1 = 周一 … 7 = 周日（同 {@link java.time.DayOfWeek#getValue()}）
 * @param open    开门时间（Asia/Shanghai）
 * @param close   关门时间，晚于 {@code open}；第一期不支持跨零点营业
 */
public record BusinessHours(int weekday, LocalTime open, LocalTime close) {

    public BusinessHours {
        if (weekday < 1 || weekday > 7) {
            throw new IllegalArgumentException("weekday 须为 1–7");
        }
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
    }
}
