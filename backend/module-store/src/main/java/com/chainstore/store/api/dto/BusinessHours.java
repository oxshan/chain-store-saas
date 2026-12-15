package com.chainstore.store.api.dto;

import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 某个星期几的营业时间（{@code store_location.business_hours} 的一项）。第一期不支持跨零点营业。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BusinessHours {

    /** 1 = 周一 … 7 = 周日（同 {@link java.time.DayOfWeek#getValue()}） */
    private Integer weekday;

    /** 开门时间（Asia/Shanghai） */
    private LocalTime open;

    /** 关门时间，晚于 {@code open} */
    private LocalTime close;
}
