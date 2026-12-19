package com.chainstore.mock.logistics.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 推送记录（{@code push_log}）。 */
@Data
@TableName("push_log")
public class PushLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private Long waybillId;
    private Integer attempt;
    private Boolean success;
    private Integer httpStatus;
    private String responseBody;
    private String error;
    private LocalDateTime createdAt;
}
