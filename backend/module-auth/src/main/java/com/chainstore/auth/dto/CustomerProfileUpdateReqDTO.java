package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 修改顾客资料请求。 */
@Data
public class CustomerProfileUpdateReqDTO {

    @NotBlank(message = "请输入昵称")
    @Size(max = 20, message = "昵称最多 20 个字")
    private String nickname;

    @Schema(description = "头像对象 key；null 表示不设置头像")
    @Size(max = 255, message = "头像 key 过长")
    @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9/_.-]*$", message = "头像 key 格式不正确")
    private String avatarKey;
}
