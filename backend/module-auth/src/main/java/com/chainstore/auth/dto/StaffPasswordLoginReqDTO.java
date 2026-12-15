package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 员工密码登录。 */
@Data
public class StaffPasswordLoginReqDTO {

    @Schema(example = "13900139000")
    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = StaffDtoPatterns.PHONE, message = "手机号格式不正确")
    private String phone;

    @NotBlank(message = "请输入密码")
    @Size(max = 64, message = "密码过长")
    private String password;
}