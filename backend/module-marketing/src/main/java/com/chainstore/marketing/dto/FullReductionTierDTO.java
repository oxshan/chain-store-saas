package com.chainstore.marketing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "满减活动阶梯")
public class FullReductionTierDTO {

    @NotNull(message = "门槛金额不能为空")
    @Min(value = 1, message = "门槛金额必须大于 0")
    @Schema(description = "门槛金额，单位分")
    private Long thresholdAmount;

    @NotNull(message = "减免金额不能为空")
    @Min(value = 1, message = "减免金额必须大于 0")
    @Schema(description = "减免金额，单位分，须小于门槛金额")
    private Long reduceAmount;
}
