package com.chainstore.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.Data;

/** 新增自提不可预约日期入参。 */
@Data
public class PickupBlackoutCreateReqDTO {

    @Schema(description = "不可预约日期（YYYY-MM-DD）")
    @NotNull(message = "日期不能为空")
    private LocalDate blackoutDate;

    @Schema(description = "原因（如店休、设备维护）")
    @Size(max = 128, message = "原因最多 128 个字符")
    private String reason;
}
