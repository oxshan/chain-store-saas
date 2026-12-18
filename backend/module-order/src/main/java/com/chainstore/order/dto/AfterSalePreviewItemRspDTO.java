package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class AfterSalePreviewItemRspDTO {
    @Schema(type = "string")
    private final Long itemOrderId;
    @Schema(description = "当前售后类型可申请数量")
    private final int availableQuantity;
    private final int quantity;
    @Schema(description = "商品退款金额（分），不含运费")
    private final Long refundAmount;
    @Schema(description = "退回的抵扣积分数")
    private final int refundPoints;
}
