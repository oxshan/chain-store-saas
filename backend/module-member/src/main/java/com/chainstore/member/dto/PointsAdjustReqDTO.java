package com.chainstore.member.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@Schema(description = "手动调整积分")
public class PointsAdjustReqDTO {

    @Schema(description = "调整的积分，正数增加、负数扣减", example = "200")
    @NotNull(message = "请输入调整的积分")
    @Min(value = -1_000_000, message = "单次最多扣减 1000000 积分")
    @Max(value = 1_000_000, message = "单次最多增加 1000000 积分")
    private Integer points;

    @Schema(description = "调整原因", example = "老客生日月关怀赠送")
    @NotBlank(message = "请填写调整原因")
    @Size(max = 200, message = "调整原因不超过 200 个字")
    private String remark;
}
