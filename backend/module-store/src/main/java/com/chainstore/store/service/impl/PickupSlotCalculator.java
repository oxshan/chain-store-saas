package com.chainstore.store.service.impl;

import com.chainstore.store.api.dto.PickupSlot;
import com.chainstore.store.convert.PickupSlotConvert;
import com.chainstore.store.model.PickupSlotBooking;
import com.chainstore.store.model.PickupSlotRule;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * 纯内存自提时段展开与匹配计算器（无 IO，便于单元测试）。
 */
public final class PickupSlotCalculator {

    public record SlotKey(LocalDate date, LocalTime start) {
    }

    private PickupSlotCalculator() {
    }

    /**
     * 展开从 {@code earliest} 起连续 {@code days} 天的自提时段，跳过不可预约日期与早于 {@code earliest} 的时段。
     */
    public static List<PickupSlot> expand(
            List<PickupSlotRule> rules,
            Set<LocalDate> blackoutDates,
            Map<SlotKey, PickupSlotBooking> bookings,
            LocalDateTime earliest,
            int days) {
        if (rules == null || rules.isEmpty() || days <= 0) {
            return List.of();
        }
        LocalDate startDate = earliest.toLocalDate();
        List<PickupSlot> result = new ArrayList<>();

        for (int offset = 0; offset < days; offset++) {
            LocalDate date = startDate.plusDays(offset);
            if (blackoutDates.contains(date)) {
                continue;
            }
            int weekday = date.getDayOfWeek().getValue();
            for (PickupSlotRule rule : rules) {
                if (!matchesWeekday(rule, weekday)) {
                    continue;
                }
                expandRuleForDate(rule, date, earliest, bookings, result);
            }
        }
        result.sort(Comparator.comparing(PickupSlot::getDate).thenComparing(PickupSlot::getStart));
        return result;
    }

    /**
     * 校验指定日期和开始时间是否落在某条规则的合法时段起点上；命中时返回该规则的 {@code capacityPerSlot} 快照。
     */
    public static OptionalInt matchRuleCapacity(List<PickupSlotRule> rules, LocalDate date, LocalTime slotStart) {
        if (rules == null || rules.isEmpty()) {
            return OptionalInt.empty();
        }
        int weekday = date.getDayOfWeek().getValue();
        for (PickupSlotRule rule : rules) {
            if (!matchesWeekday(rule, weekday)) {
                continue;
            }
            LocalTime current = rule.getStartTime();
            int step = rule.getSlotMinutes();
            while (current != null && step > 0) {
                LocalTime next = current.plusMinutes(step);
                if (!next.isAfter(current) || next.isAfter(rule.getEndTime())) {
                    break;
                }
                if (current.equals(slotStart)) {
                    return OptionalInt.of(rule.getCapacityPerSlot());
                }
                current = next;
            }
        }
        return OptionalInt.empty();
    }

    private static void expandRuleForDate(
            PickupSlotRule rule,
            LocalDate date,
            LocalDateTime earliest,
            Map<SlotKey, PickupSlotBooking> bookings,
            List<PickupSlot> out) {
        LocalTime current = rule.getStartTime();
        int step = rule.getSlotMinutes();
        while (current != null && step > 0) {
            LocalTime next = current.plusMinutes(step);
            // 跨午夜或超出结束时间停止
            if (!next.isAfter(current) || next.isAfter(rule.getEndTime())) {
                break;
            }
            if (!LocalDateTime.of(date, current).isBefore(earliest)) {
                PickupSlotBooking booking = bookings.get(new SlotKey(date, current));
                int capacity = booking != null ? booking.getCapacity() : rule.getCapacityPerSlot();
                int booked = booking != null ? booking.getBooked() : 0;
                int remaining = Math.max(0, capacity - booked);
                out.add(PickupSlot.builder()
                        .date(date)
                        .start(current)
                        .end(next)
                        .capacity(capacity)
                        .remaining(remaining)
                        .build());
            }
            current = next;
        }
    }

    private static boolean matchesWeekday(PickupSlotRule rule, int weekday) {
        return PickupSlotConvert.parseWeekdays(rule.getWeekdays()).contains(weekday);
    }
}
