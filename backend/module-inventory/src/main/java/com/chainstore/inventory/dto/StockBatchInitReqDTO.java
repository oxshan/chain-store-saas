package com.chainstore.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 批量录入初始库存请求（单次最多 200 条）。 */
@Data
public class StockBatchInitReqDTO {

    @Schema(description = "初始库存明细列表（1–200 条）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "录入明细不能为空")
    @Size(max = 200, message = "单次最多录入 200 条")
    @Valid
    private List<StockBatchInitItemReqDTO> items;

    @Schema(description = "原因（可选，默认「批量录入初始库存」）")
    @Size(max = 255, message = "原因长度不能超过 255 字符")
    private String reason;
}
