package com.chainstore.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 获取员工登录验证码。 */
@Data
public class StaffSmsCodeReqDTO {

    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = StaffDtoPatterns.PHONE, message = "手机号格式不正确")
    private String phone;
}