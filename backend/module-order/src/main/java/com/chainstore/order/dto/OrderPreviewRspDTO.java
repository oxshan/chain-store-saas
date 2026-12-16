package com.chainstore.order.dto;

import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderPreviewRspDTO {
    @Schema(type = "string")
    private Long storeId;
    private OrderFulfillmentType fulfillmentType;
    @Schema(description = "仅快递和仅自提混选时为 true，此时返回分组和商品行，不报价")
    private Boolean fulfillmentConflict;
    private List<OrderPreviewGroupRspDTO> groups;
    private List<OrderPreviewItemRspDTO> items;
    @Schema(nullable = true)
    private OrderAmountsRspDTO totals;
    private List<ApplicableCouponDTO> availableCoupons;
    private List<ApplicableCouponDTO> unavailableCoupons;
    @Schema(type = "string", nullable = true)
    private Long memberCouponId;
    @Schema(description = "券后最多可用积分，本次实际使用见 totals.pointsUsed")
    private Integer usablePoints;
    @Schema(description = "券后最大可抵扣金额，单位分，本次实际抵扣见 totals.pointsAmount")
    private Long maxPointsAmount;
    @Schema(nullable = true, description = "自提最早可取时间，仍需查询可预约时段")
    private LocalDateTime earliestPickupTime;
    @Schema(nullable = true, description = "仅快递且包含预订商品时有值")
    private LocalDate expectedShipDate;
}
