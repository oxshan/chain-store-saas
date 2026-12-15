package com.chainstore.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * 设置预警值请求：支持单条（直接传 {@code locationId + skuId + warnThreshold}）或批量（传 {@code items}）。
 */
@Data
public class WarnThresholdUpdateReqDTO {

    @Schema(description = "单条设置：库存点 ID")
    private Long locationId;

    @Schema(description = "单条设置：SKU ID")
    private Long skuId;

    @Schema(description = "单条设置：预警值（≥ 0，0 表示关闭预警）")
    @Min(value = 0, message = "预警值不能为负数")
    private Integer warnThreshold;

    @Schema(description = "批量设置明细列表（最多 200 条）")
    @Size(max = 200, message = "单次最多设置 200 条")
    @Valid
    private List<WarnThresholdItemReqDTO> items;
}
