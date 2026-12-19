package com.chainstore.mock.wechatpay.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 回调通知（{@code notification}）。 */
@Data
@TableName("notification")
public class Notification {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String notifyId;
    private String eventType;
    private String bizNo;
    private String subMchid;
    private String notifyUrl;
    private String body;
    private String plainResource;
    private String status;
    private Integer autoAttempts;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
