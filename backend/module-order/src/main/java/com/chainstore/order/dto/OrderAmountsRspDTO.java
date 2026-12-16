package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@Schema(description = "金额单位分，商品行不含运费，汇总实付含运费")
public class OrderAmountsRspDTO {
    private Long goodsAmount;
    private Long fullReductionAmount;
    private Long couponAmount;
    @Schema(description = "满减与优惠券的合计")
    private Long promotionAmount;
    private Integer pointsUsed;
    private Long pointsAmount;
    private Long freightAmount;
    private Long payAmount;
}
