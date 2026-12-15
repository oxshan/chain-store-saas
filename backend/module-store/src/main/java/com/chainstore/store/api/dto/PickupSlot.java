package com.chainstore.store.api.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一个自提时段。{@code date + start} 是预约时段的标识。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupSlot {

    /** 日期（Asia/Shanghai） */
    private LocalDate date;

    /** 开始时间 */
    private LocalTime start;

    /** 结束时间 */
    private LocalTime end;

    /** 接单上限 */
    private Integer capacity;

    /** 剩余可约数，≥ 0；为 0 表示已约满（C 端置灰） */
    private Integer remaining;
}
