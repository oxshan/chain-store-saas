package com.chainstore.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;
import lombok.Data;

/** 单日营业时间入参。 */
@Data
public class BusinessHoursReqDTO {

    @Schema(description = "星期：1=周一 .. 7=周日")
    @NotNull(message = "星期不能为空")
    @Min(value = 1, message = "星期范围为 1 到 7")
    @Max(value = 7, message = "星期范围为 1 到 7")
    private Integer weekday;

    @Schema(description = "开始营业时间，如 09:00")
    @NotNull(message = "开始营业时间不能为空")
    private LocalTime open;

    @Schema(description = "结束营业时间，如 21:00")
    @NotNull(message = "结束营业时间不能为空")
    private LocalTime close;
}
