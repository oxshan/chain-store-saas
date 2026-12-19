package com.chainstore.auth.dto;

import com.chainstore.auth.enums.SmsScene;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 获取顾客短信验证码请求。 */
@Data
public class CustomerSmsCodeReqDTO {

    @Schema(description = "手机号", example = "13800138000")
    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = CustomerDtoPatterns.PHONE, message = "手机号格式不正确")
    private String phone;

    @Schema(description = "场景")
    @NotNull(message = "场景不能为空")
    private SmsScene scene;
}
