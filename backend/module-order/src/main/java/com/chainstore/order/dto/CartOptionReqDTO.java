package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CartOptionReqDTO {

    @Schema(type = "string", description = "当前门店商品详情的加购项 ID")
    @NotNull(message = "请选择加购项")
    @Positive(message = "加购项 ID 必须为正数")
    private Long optionId;

    @NotBlank(message = "请填写加购项内容")
    @Size(max = 200, message = "加购项内容最多 200 个字")
    private String value;
}
