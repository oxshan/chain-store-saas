package com.chainstore.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 分包发货请求中的单条商品明细。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderShipmentItemReqDTO {

    @NotNull(message = "商品明细 ID 不能为空")
    private Long itemOrderId;

    @NotNull(message = "发货数量不能为空")
    @Min(value = 1, message = "发货数量必须大于 0")
    private Integer quantity;
}
