package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 申请人获取进度查询短信验证码请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicantSmsCodeReqDTO {

    @Schema(description = "申请时填写的联系人手机号")
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确")
    private String contactPhone;
}
