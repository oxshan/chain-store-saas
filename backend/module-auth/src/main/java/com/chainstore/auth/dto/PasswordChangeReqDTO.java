package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 设置 / 修改密码。 */
@Data
public class PasswordChangeReqDTO {

    @Schema(description = "原密码；账号还没有设置过密码时不传")
    @Size(max = 64, message = "密码过长")
    private String oldPassword;

    @NotBlank(message = "请输入新密码")
    @Pattern(regexp = StaffDtoPatterns.PASSWORD, message = StaffDtoPatterns.PASSWORD_MESSAGE)
    private String newPassword;
}