package com.chainstore.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 自提时段规则出参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupSlotRuleRspDTO {

    private Long id;
    private Long locationId;

    @Schema(description = "适用星期列表，1=周一 .. 7=周日")
    @Builder.Default
    private List<Integer> weekdays = new ArrayList<>();

    private LocalTime startTime;
    private LocalTime endTime;
    private Integer slotMinutes;
    private Integer capacityPerSlot;
}
