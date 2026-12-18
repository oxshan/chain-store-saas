package com.chainstore.order.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——今日待处理数量汇总。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardPendingRspDTO {

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "待发货数（快递 SHOP 单且状态为 PAID，与订单列表 fulfillmentType=EXPRESS&status=PAID 一致）")
    private long pendingShipmentCount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "待自提数（自提 SHOP 单且状态为 PAID，含超期未取，与订单列表 fulfillmentType=PICKUP&status=PAID 一致）")
    private long pendingPickupCount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "其中超期未取自提数（与订单列表 pickupOverdue=true 按同一 Clock 及 Asia/Shanghai 实时判定口径一致）")
    private long overduePickupCount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "售后待审核数（ord_after_sale.status = PENDING_REVIEW，与售后列表 status=PENDING_REVIEW 一致）")
    private long pendingAfterSaleCount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "库存预警数（warn_threshold > 0 且 available <= warn_threshold，与库存列表 lowStockOnly=true 一致）")
    private long stockWarningCount;
}
