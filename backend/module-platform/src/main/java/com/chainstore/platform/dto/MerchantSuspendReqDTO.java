package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 停用商户请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantSuspendReqDTO {

    @Schema(description = "停用原因")
    @Size(max = 255, message = "最长 255 个字符")
    private String reason;
}
