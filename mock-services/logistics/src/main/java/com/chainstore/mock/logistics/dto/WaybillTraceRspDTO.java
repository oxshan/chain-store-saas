package com.chainstore.mock.logistics.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 轨迹视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WaybillTraceRspDTO {

    private LocalDateTime time;
    private String state;
    private String stateName;
    private String context;
}
