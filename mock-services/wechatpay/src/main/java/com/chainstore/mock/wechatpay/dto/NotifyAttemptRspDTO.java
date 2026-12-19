package com.chainstore.mock.wechatpay.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 控制台展示的回调推送尝试视图。 */
@Data
public class NotifyAttemptRspDTO {

    private boolean manual;
    private String requestHeaders;
    private Integer responseStatus;
    private String responseBody;
    private String error;
    private boolean success;
    private int durationMs;
    private LocalDateTime createdAt;
}
