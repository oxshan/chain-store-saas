package com.chainstore.store.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.store.api.dto.PickupSlot;
import com.chainstore.store.model.PickupSlotBooking;
import com.chainstore.store.model.PickupSlotRule;
import com.chainstore.store.service.impl.PickupSlotCalculator.SlotKey;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PickupSlotCalculatorTest {

    private static PickupSlotRule rule(String weekdays, String start, String end, int minutes, int capacity) {
        PickupSlotRule r = new PickupSlotRule();
        r.setWeekdays(weekdays);
        r.setStartTime(LocalTime.parse(start));
        r.setEndTime(LocalTime.parse(end));
        r.setSlotMinutes(minutes);
        r.setCapacityPerSlot(capacity);
        return r;
    }

    @Test
    void expandsRulesRespectingEarliestBlackoutsWeekdaysAndBookings() {
        // 2026-12-21 is Monday (1), 2026-12-22 is Tuesday (2), 2026-12-23 is Wednesday (3)
        PickupSlotRule monWed = rule("1,3", "10:00", "13:00", 60, 10);
        PickupSlotRule tue = rule("2", "14:00", "16:00", 60, 5);

        PickupSlotBooking fullBooking = new PickupSlotBooking();
        fullBooking.setSlotDate(LocalDate.of(2026, 12, 21));
        fullBooking.setSlotStart(LocalTime.of(11, 0));
        fullBooking.setCapacity(10);
        fullBooking.setBooked(10);

        PickupSlotBooking partialBooking = new PickupSlotBooking();
        partialBooking.setSlotDate(LocalDate.of(2026, 12, 21));
        partialBooking.setSlotStart(LocalTime.of(12, 0));
        partialBooking.setCapacity(8);
        partialBooking.setBooked(3);

        List<PickupSlot> slots = PickupSlotCalculator.expand(
                List.of(monWed, tue),
                Set.of(LocalDate.of(2026, 12, 22)), // Tuesday is blackout
                Map.of(
                        new SlotKey(LocalDate.of(2026, 12, 21), LocalTime.of(11, 0)), fullBooking,
                        new SlotKey(LocalDate.of(2026, 12, 21), LocalTime.of(12, 0)), partialBooking),
                LocalDateTime.of(2026, 12, 21, 10, 30),
                3);

        // Monday 10:00 filtered out (< 10:30); Monday 11:00 full (remaining=0); Monday 12:00 remaining=5 (capacity snapshot 8)
        // Tuesday skipped (blackout); Wednesday 10:00, 11:00, 12:00 all remaining=10
        assertThat(slots).hasSize(5);
        assertThat(slots.get(0).getDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(slots.get(0).getStart()).isEqualTo(LocalTime.of(11, 0));
        assertThat(slots.get(0).getRemaining()).isEqualTo(0);

        assertThat(slots.get(1).getStart()).isEqualTo(LocalTime.of(12, 0));
        assertThat(slots.get(1).getCapacity()).isEqualTo(8);
        assertThat(slots.get(1).getRemaining()).isEqualTo(5);

        assertThat(slots.get(2).getDate()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(slots.get(2).getStart()).isEqualTo(LocalTime.of(10, 0));
        assertThat(slots.get(2).getRemaining()).isEqualTo(10);
    }

    @Test
    void matchesExactSlotStartAndRejectsOffGridOrWrongWeekday() {
        PickupSlotRule mon = rule("1", "09:00", "11:00", 60, 12);

        assertThat(PickupSlotCalculator.matchRuleCapacity(List.of(mon), LocalDate.of(2026, 12, 21), LocalTime.of(9, 0)))
                .hasValue(12);
        assertThat(PickupSlotCalculator.matchRuleCapacity(List.of(mon), LocalDate.of(2026, 12, 21), LocalTime.of(10, 0)))
                .hasValue(12);
        // 11:00 is endTime, not a valid start
        assertThat(PickupSlotCalculator.matchRuleCapacity(List.of(mon), LocalDate.of(2026, 12, 21), LocalTime.of(11, 0)))
                .isEmpty();
        // 09:30 is off-grid
        assertThat(PickupSlotCalculator.matchRuleCapacity(List.of(mon), LocalDate.of(2026, 12, 21), LocalTime.of(9, 30)))
                .isEmpty();
        // Tuesday does not match
        assertThat(PickupSlotCalculator.matchRuleCapacity(List.of(mon), LocalDate.of(2026, 12, 22), LocalTime.of(9, 0)))
                .isEmpty();
    }
}
