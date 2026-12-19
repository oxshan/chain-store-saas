package com.chainstore.mock.sms.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 发送短信接口的成功返回。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SmsSendRspDTO {

    private String messageId;
}
