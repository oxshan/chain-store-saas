package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请审核通过请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationApproveReqDTO {

    @Schema(description = "分配的套餐")
    @NotNull(message = "不能为空")
    private Long planId;

    @Schema(description = "套餐有效期至")
    @NotNull(message = "不能为空")
    private LocalDateTime planExpireAt;
}
