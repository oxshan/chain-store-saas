package com.chainstore.order.dto;

import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AfterSaleCreateRspDTO {

    @Schema(type = "string", description = "售后单 ID")
    private Long id;

    @Schema(description = "售后单号")
    private String afterSaleNo;

    @Schema(description = "售后类型")
    private AfterSaleType type;

    @Schema(description = "售后状态")
    private AfterSaleStatus status;

    @Schema(description = "现金退款金额（分），含运费")
    private Long refundAmount;

    @Schema(description = "退回抵扣积分总数")
    private Integer refundPoints;
}
