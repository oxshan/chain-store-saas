package com.chainstore.order.dto;

import com.chainstore.order.convert.AfterSaleOrderIdDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.util.List;
import lombok.Data;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
public class AfterSalePreviewReqDTO {

    @Schema(type = "string", description = "店铺订单 ID")
    @JsonDeserialize(using = AfterSaleOrderIdDeserializer.class)
    @NotNull(message = "请选择店铺订单")
    @Positive(message = "店铺订单 ID 必须为正整数")
    private Long shopOrderId;

    @Schema(allowableValues = {"REFUND_ONLY", "RETURN_REFUND"})
    @NotNull(message = "请选择售后类型")
    @Pattern(regexp = "REFUND_ONLY|RETURN_REFUND", message = "售后类型无效")
    private String type;

    @NotEmpty(message = "请选择售后商品")
    private List<@Valid @NotNull(message = "售后商品不能为空") AfterSalePreviewItemReqDTO> items;
}
