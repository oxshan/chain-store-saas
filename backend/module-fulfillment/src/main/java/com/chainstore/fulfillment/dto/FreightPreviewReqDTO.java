package com.chainstore.fulfillment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费试算请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightPreviewReqDTO {

    @Schema(description = "已保存的模板 ID；与 template 二选一")
    private Long templateId;

    @Schema(description = "编辑中（未保存）的模板内容；与 templateId 二选一")
    @Valid
    private FreightTemplateSaveReqDTO template;

    @Schema(description = "收货省编码", example = "330000")
    @NotBlank(message = "请选择收货省份")
    private String provinceCode;

    @Schema(description = "件数")
    @NotNull(message = "请填写件数")
    @Min(value = 1, message = "件数至少为 1")
    @Max(value = 100_000, message = "件数过大")
    private Integer quantity;

    @Schema(description = "总重量（克），按重量计费时使用")
    @Min(value = 0, message = "重量不能小于 0")
    @Max(value = 1_000_000_000, message = "重量过大")
    private Long weightGrams;

    @Schema(description = "商品金额（分），用于判断满额包邮")
    @Min(value = 0, message = "商品金额不能小于 0")
    @Max(value = 10_000_000_000L, message = "商品金额过大")
    private Long goodsAmount;
}
