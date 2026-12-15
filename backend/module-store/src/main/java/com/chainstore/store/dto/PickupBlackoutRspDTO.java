package com.chainstore.store.dto;

import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 自提不可预约日期出参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupBlackoutRspDTO {

    private Long id;
    private Long locationId;
    private LocalDate blackoutDate;
    private String reason;
}
