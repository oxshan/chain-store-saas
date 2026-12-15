package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class CartStoreReqDTO {

    @Schema(type = "string", description = "当前门店 ID")
    @NotNull(message = "请选择门店")
    @Positive(message = "门店 ID 必须为正数")
    private Long storeId;
}
