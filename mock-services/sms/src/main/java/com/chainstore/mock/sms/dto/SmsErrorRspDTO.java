package com.chainstore.mock.sms.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 接口错误响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SmsErrorRspDTO {

    private String code;
    private String message;
}
