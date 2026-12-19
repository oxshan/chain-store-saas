package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请驳回请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationRejectReqDTO {

    @Schema(description = "驳回原因，申请人可见")
    @NotBlank(message = "请填写驳回原因")
    @Size(max = 255, message = "最长 255 个字符")
    private String reason;
}
