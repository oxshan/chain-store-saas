package com.chainstore.mock.logistics.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 推送记录视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PushLogRspDTO {

    private long taskId;
    private int attempt;
    private boolean success;
    private Integer httpStatus;
    private String responseBody;
    private String error;
    private LocalDateTime createdAt;
}
