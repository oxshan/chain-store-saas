package com.chainstore.mock.logistics.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 推送任务视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PushTaskRspDTO {

    private long taskId;
    private String trigger;
    private String status;
    private int attempts;
    private String param;
    private String sign;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
}
