package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;

@Data
public class AfterSalePreviewRspDTO {
    private final List<AfterSalePreviewItemRspDTO> items;
    @Schema(description = "可退运费（分）")
    private final Long freightAmount;
    @Schema(description = "本次预计现金退款总额（分），含运费")
    private final Long refundAmount;
    @Schema(description = "本次退回的抵扣积分总数")
    private final int refundPoints;
}
