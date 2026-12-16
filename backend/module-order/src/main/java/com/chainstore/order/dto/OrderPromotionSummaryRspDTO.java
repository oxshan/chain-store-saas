package com.chainstore.order.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单优惠与积分抵扣摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderPromotionSummaryRspDTO {

    private Long fullReductionAmount;
    private Long couponAmount;
    private Long memberCouponId;
    private Integer pointsUsed;
    private Long pointsAmount;
    private List<OrderFullReductionHitRspDTO> fullReductions;
}
