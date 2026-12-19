package com.chainstore.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 申请人短信验证码发送响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicantSmsCodeRspDTO {

    /** 多少秒后可以再次获取。 */
    private int retryAfterSeconds;
}
