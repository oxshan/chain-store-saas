package com.chainstore.mock.wechatpay.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 控制台展示的回调通知视图。 */
@Data
public class NotificationRspDTO {

    private long id;
    private String notifyId;
    private String eventType;
    private String bizNo;
    private String subMchid;
    private String body;
    private String plainResource;
    private String status;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
}
