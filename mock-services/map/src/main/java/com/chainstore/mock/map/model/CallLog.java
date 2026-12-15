package com.chainstore.mock.map.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 调用记录（{@code call_log}）。 */
@Data
@TableName("call_log")
public class CallLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** geo / regeo / ip / inputtips；路径不存在时为请求路径 */
    private String api;
    /** 请求参数（key、sig 已打码） */
    private String requestQuery;
    private String clientIp;
    private String status;
    private String infocode;
    private String responseBody;
    private Integer durationMs;
    private LocalDateTime createdAt;
}
