package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 员工验证码登录。 */
@Data
public class StaffSmsLoginReqDTO {

    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = StaffDtoPatterns.PHONE, message = "手机号格式不正确")
    private String phone;

    @Schema(description = "6 位验证码")
    @NotBlank(message = "请输入验证码")
    @Pattern(regexp = "^\\d{6}$", message = "验证码是 6 位数字")
    private String code;
}