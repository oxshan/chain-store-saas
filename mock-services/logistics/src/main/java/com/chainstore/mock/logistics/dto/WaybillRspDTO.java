package com.chainstore.mock.logistics.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 运单视图。 */
@Data
public class WaybillRspDTO {

    private String com;
    private String num;
    private String state;
    private String stateName;
    private String monitorStatus;
    private boolean autoAdvance;
    private LocalDateTime nextAdvanceAt;
    private boolean subscribed;
    private String callbackUrl;
    private String resultv2;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
