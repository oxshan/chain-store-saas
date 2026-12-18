package com.chainstore.order.dto;

import com.chainstore.order.convert.AfterSaleOrderIdDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
public class AfterSaleCreateReqDTO {

    @Schema(type = "string", description = "店铺订单 ID")
    @JsonDeserialize(using = AfterSaleOrderIdDeserializer.class)
    @NotNull(message = "请选择店铺订单")
    @Positive(message = "店铺订单 ID 必须为正整数")
    private Long shopOrderId;

    @Schema(allowableValues = {"REFUND_ONLY", "RETURN_REFUND"}, description = "售后类型")
    @NotNull(message = "请选择售后类型")
    @Pattern(regexp = "REFUND_ONLY|RETURN_REFUND", message = "售后类型无效")
    private String type;

    @NotEmpty(message = "请选择售后商品")
    private List<@Valid @NotNull(message = "售后商品不能为空") AfterSaleCreateItemReqDTO> items;

    @Schema(description = "申请原因，最多 64 个字符")
    @NotBlank(message = "请填写申请原因")
    @Size(max = 64, message = "申请原因不能超过64个字符")
    private String reason;

    @Schema(nullable = true, description = "补充说明，最多 500 个字符")
    @Size(max = 500, message = "补充说明不能超过500个字符")
    private String description;
}
