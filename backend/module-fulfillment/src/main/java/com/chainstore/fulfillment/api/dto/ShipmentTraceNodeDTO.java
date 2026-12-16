package com.chainstore.fulfillment.api.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单条物流轨迹跨模块传输对象。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentTraceNodeDTO {

    private Long id;
    private LocalDateTime traceTime;
    private String context;
    private String state;
    private String areaName;
}
