package com.chainstore.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单命中的单条满减活动优惠摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderFullReductionHitRspDTO {

    private Long activityId;
    private Long discountAmount;
}
