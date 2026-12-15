package com.chainstore.order.dto;

import com.chainstore.order.convert.CartQuantityDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
@EqualsAndHashCode(callSuper = true)
public class CartAddReqDTO extends CartStoreReqDTO {

    public static final int MAX_QTY = 999;

    @Schema(type = "string", description = "总部 SKU ID")
    @NotNull(message = "请选择商品规格")
    @Positive(message = "总部 SKU ID 必须为正数")
    private Long hqSkuId;

    @JsonDeserialize(using = CartQuantityDeserializer.class)
    @NotNull(message = "请填写商品件数")
    @Positive(message = "商品件数必须为正数")
    @Max(value = MAX_QTY, message = "商品件数不能超过 999")
    private Integer qty;

    @Schema(description = "可省略，null 和空数组均表示未选加购项")
    @Size(max = 10, message = "加购项最多 10 个")
    private List<@Valid @NotNull(message = "加购项不能为空") CartOptionReqDTO> options;
}
