package com.chainstore.mock.sms.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟短信（{@code sms_message}）。 */
@Data
@TableName("sms_message")
public class SmsMessage {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String messageId;
    private String phone;
    private String templateCode;
    private String params;
    private String content;
    private LocalDateTime createdAt;
}
