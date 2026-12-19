package com.chainstore.platform.dto;

import com.chainstore.platform.enums.EnableStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 套餐新建 / 更新请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanSaveReqDTO {

    @Schema(description = "套餐名称")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String name;

    @Schema(description = "门店 + 仓库总数上限")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 10000, message = "不能超过 10000")
    private Integer maxStores;

    @Schema(description = "商品数上限")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 1000000, message = "不能超过 1000000")
    private Integer maxProducts;

    @Schema(description = "状态；新建时默认 ACTIVE，更新时不传则不变")
    private EnableStatus status;
}
