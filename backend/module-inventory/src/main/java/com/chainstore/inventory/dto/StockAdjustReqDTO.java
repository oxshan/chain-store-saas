package com.chainstore.inventory.dto;

import com.chainstore.inventory.api.dto.StockBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 手工入库 / 出库请求。 */
@Data
public class StockAdjustReqDTO {

    @Schema(description = "库存点 ID", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "库存点不能为空")
    private Long locationId;

    @Schema(description = "SKU ID", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "SKU 不能为空")
    private Long skuId;

    @Schema(description = "业务类型：MANUAL_IN（手工入库）或 MANUAL_OUT（手工出库）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "业务类型不能为空")
    private StockBizType bizType;

    @Schema(description = "变动数量（必须大于 0）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "数量不能为空")
    @Min(value = 1, message = "数量必须大于 0")
    private Integer quantity;

    @Schema(description = "变动原因（必填，≤ 255 字符）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "原因不能为空")
    @Size(max = 255, message = "原因长度不能超过 255 字符")
    private String reason;

    @Schema(description = "手工单号（可选，≤ 64 字符；不传由后端自动生成）")
    @Size(max = 64, message = "单号长度不能超过 64 字符")
    private String bizNo;
}
