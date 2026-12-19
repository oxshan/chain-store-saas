package com.chainstore.platform.dto;

import com.chainstore.platform.enums.EnableStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 套餐状态变更请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanStatusReqDTO {

    @Schema(description = "ACTIVE / DISABLED")
    @NotNull(message = "不能为空")
    private EnableStatus status;
}
