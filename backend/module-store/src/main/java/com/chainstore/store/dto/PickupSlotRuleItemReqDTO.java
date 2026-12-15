package com.chainstore.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;
import java.util.List;
import lombok.Data;

/** 单条自提时段规则入参。 */
@Data
public class PickupSlotRuleItemReqDTO {

    @Schema(description = "适用星期列表，1=周一 .. 7=周日")
    @NotEmpty(message = "适用星期不能为空")
    private List<@NotNull(message = "星期不能为空") @Min(value = 1, message = "星期范围为 1 到 7") @Max(value = 7, message = "星期范围为 1 到 7") Integer> weekdays;

    @Schema(description = "开始时间，如 10:00")
    @NotNull(message = "开始时间不能为空")
    private LocalTime startTime;

    @Schema(description = "结束时间，如 21:00")
    @NotNull(message = "结束时间不能为空")
    private LocalTime endTime;

    @Schema(description = "每段时长（分钟），如 60")
    @NotNull(message = "时段时长不能为空")
    @Min(value = 15, message = "时段时长最少 15 分钟")
    @Max(value = 480, message = "时段时长最多 480 分钟")
    private Integer slotMinutes;

    @Schema(description = "每时段接单上限")
    @NotNull(message = "每时段接单上限不能为空")
    @Min(value = 1, message = "每时段接单上限至少为 1")
    @Max(value = 10000, message = "每时段接单上限不能超过 10000")
    private Integer capacityPerSlot;
}
