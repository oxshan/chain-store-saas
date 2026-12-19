package com.chainstore.mock.wechatpay.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 回调推送尝试记录（{@code notify_attempt}）。 */
@Data
@TableName("notify_attempt")
public class NotifyAttempt {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long notificationId;
    private Boolean manual;
    private String requestHeaders;
    private Integer responseStatus;
    private String responseBody;
    private String error;
    private Boolean success;
    private Integer durationMs;
    private LocalDateTime createdAt;
}
