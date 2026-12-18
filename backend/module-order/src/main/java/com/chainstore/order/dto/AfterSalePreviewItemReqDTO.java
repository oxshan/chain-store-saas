package com.chainstore.order.dto;

import com.chainstore.order.convert.AfterSaleOrderIdDeserializer;
import com.chainstore.order.convert.CartQuantityDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
public class AfterSalePreviewItemReqDTO {

    @Schema(type = "string", description = "商品订单 ID")
    @JsonDeserialize(using = AfterSaleOrderIdDeserializer.class)
    @NotNull(message = "请选择商品订单")
    @Positive(message = "商品订单 ID 必须为正整数")
    private Long itemOrderId;

    @JsonDeserialize(using = CartQuantityDeserializer.class)
    @NotNull(message = "请填写售后数量")
    @Positive(message = "售后数量必须为正整数")
    private Integer quantity;
}
