package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 顾客信息响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CustomerRspDTO {

    private Long id;

    @Schema(description = "脱敏手机号", example = "138****8000")
    private String phone;

    private String nickname;

    @Schema(description = "头像对象 key；未设置为 null")
    private String avatarKey;
}
