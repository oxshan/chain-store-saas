package com.chainstore.store.api.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 一个自提时段。
 *
 * @param date      日期（Asia/Shanghai）
 * @param start     开始时间；与 {@code date} 一起作为预约 / 释放时段的标识
 * @param end       结束时间
 * @param capacity  接单上限
 * @param remaining 剩余可约数，≥ 0；为 0 表示已约满（C 端置灰）
 */
public record PickupSlot(LocalDate date, LocalTime start, LocalTime end, int capacity, int remaining) {

    public boolean available() {
        return remaining > 0;
    }
}
