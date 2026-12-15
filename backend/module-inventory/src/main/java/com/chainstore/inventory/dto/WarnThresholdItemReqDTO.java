package com.chainstore.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 预警值设置的单行明细。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarnThresholdItemReqDTO {

    @Schema(description = "库存点 ID", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "库存点不能为空")
    private Long locationId;

    @Schema(description = "SKU ID", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "SKU 不能为空")
    private Long skuId;

    @Schema(description = "预警值（≥ 0，0 表示关闭预警）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "预警值不能为空")
    @Min(value = 0, message = "预警值不能为负数")
    private Integer warnThreshold;
}
