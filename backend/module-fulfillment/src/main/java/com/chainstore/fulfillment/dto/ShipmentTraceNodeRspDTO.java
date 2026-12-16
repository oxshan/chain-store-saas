package com.chainstore.fulfillment.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单条物流轨迹响应 DTO。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentTraceNodeRspDTO {

    private Long id;
    private LocalDateTime traceTime;
    private String context;
    private String state;
    private String areaName;
}
