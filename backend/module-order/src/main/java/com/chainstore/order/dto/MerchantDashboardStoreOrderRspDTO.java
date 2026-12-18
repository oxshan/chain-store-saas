package com.chainstore.order.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——单门店今日订单统计项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardStoreOrderRspDTO {

    @Schema(type = "string", description = "门店 / 库存点 ID（JSON 序列化为字符串）")
    private Long locationId;

    @Schema(description = "门店 / 库存点名称")
    private String locationName;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "该门店今日已支付 SHOP 单数（status IN PAID/SHIPPED/RECEIVED/COMPLETED/CLOSED 且 pay_time 在 Asia/Shanghai 当日）")
    private long orderCount;

    @Schema(description = "该门店今日实付金额（分，status IN PAID/SHIPPED/RECEIVED/COMPLETED/CLOSED 且 pay_time 在 Asia/Shanghai 当日）")
    private long paidAmount;
}
