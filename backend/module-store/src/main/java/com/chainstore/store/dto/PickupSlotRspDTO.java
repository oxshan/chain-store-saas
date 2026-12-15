package com.chainstore.store.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端可预约自提时段出参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupSlotRspDTO {

    private LocalDate date;
    private LocalTime start;
    private LocalTime end;
    private Integer capacity;
    private Integer remaining;
}
