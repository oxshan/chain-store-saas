package com.chainstore.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新建 / 修改分类。 */
@Data
public class CategorySaveReqDTO {

    @Schema(description = "上级分类 ID；不传或 0 = 一级分类。分类最多两级")
    private Long parentId;

    @NotBlank(message = "请填写分类名称")
    @Size(max = 32, message = "分类名称最多 32 个字")
    private String name;

    @Schema(description = "排序值，小的在前；默认 0")
    @Min(value = 0, message = "排序值不能小于 0")
    @Max(value = 999999, message = "排序值不能大于 999999")
    private Integer sort;
}
