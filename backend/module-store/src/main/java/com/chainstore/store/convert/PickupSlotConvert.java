package com.chainstore.store.convert;

import com.chainstore.store.api.dto.PickupSlot;
import com.chainstore.store.dto.PickupBlackoutRspDTO;
import com.chainstore.store.dto.PickupSlotRspDTO;
import com.chainstore.store.dto.PickupSlotRuleRspDTO;
import com.chainstore.store.model.PickupBlackout;
import com.chainstore.store.model.PickupSlotRule;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** 自提时段规则、不可预约日期、时段结果转换。 */
public final class PickupSlotConvert {

    private PickupSlotConvert() {
    }

    public static PickupSlotRuleRspDTO toRuleRsp(PickupSlotRule rule) {
        return PickupSlotRuleRspDTO.builder()
                .id(rule.getId())
                .locationId(rule.getLocationId())
                .weekdays(parseWeekdays(rule.getWeekdays()))
                .startTime(rule.getStartTime())
                .endTime(rule.getEndTime())
                .slotMinutes(rule.getSlotMinutes())
                .capacityPerSlot(rule.getCapacityPerSlot())
                .build();
    }

    public static PickupBlackoutRspDTO toBlackoutRsp(PickupBlackout blackout) {
        return PickupBlackoutRspDTO.builder()
                .id(blackout.getId())
                .locationId(blackout.getLocationId())
                .blackoutDate(blackout.getBlackoutDate())
                .reason(blackout.getReason())
                .build();
    }

    public static PickupSlotRspDTO toSlotRsp(PickupSlot slot) {
        return PickupSlotRspDTO.builder()
                .date(slot.getDate())
                .start(slot.getStart())
                .end(slot.getEnd())
                .capacity(slot.getCapacity())
                .remaining(slot.getRemaining())
                .build();
    }

    public static List<Integer> parseWeekdays(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::valueOf)
                .distinct()
                .sorted()
                .toList();
    }

    public static String joinWeekdays(List<Integer> weekdays) {
        return weekdays.stream()
                .distinct()
                .sorted()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
    }
}
