package com.chainstore.mock.sms.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 查询短信返回的单条记录。 */
@Data
public class SmsMessageRspDTO {

    private String messageId;
    private String phone;
    private String templateCode;
    private String content;
    private LocalDateTime createdAt;
}
