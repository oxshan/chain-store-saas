package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 平台管理员登录请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlatformLoginReqDTO {

    @Schema(description = "管理员账号")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String username;

    @Schema(description = "登录密码")
    @NotBlank(message = "不能为空")
    @Size(max = 128, message = "最长 128 个字符")
    private String password;
}
