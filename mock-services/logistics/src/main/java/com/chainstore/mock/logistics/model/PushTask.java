package com.chainstore.mock.logistics.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 推送任务（{@code push_task}）。 */
@Data
@TableName("push_task")
public class PushTask {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SENDING = "SENDING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_ABANDONED = "ABANDONED";
    public static final String STATUS_SUPERSEDED = "SUPERSEDED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long waybillId;
    private String triggerType;
    private String callbackUrl;
    private String param;
    private String sign;
    private String status;
    private Integer attempts;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
