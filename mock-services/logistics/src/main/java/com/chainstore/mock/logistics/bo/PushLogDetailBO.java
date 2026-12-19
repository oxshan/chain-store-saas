package com.chainstore.mock.logistics.bo;

import java.time.LocalDateTime;
import lombok.Data;

/** 推送记录连表查询结果（含所属任务的触发类型与任务状态）。 */
@Data
public class PushLogDetailBO {

    private Long id;
    private Long taskId;
    private Long waybillId;
    private String triggerType;
    private String taskStatus;
    private Integer attempt;
    private Boolean success;
    private Integer httpStatus;
    private String responseBody;
    private String error;
    private LocalDateTime createdAt;
}
