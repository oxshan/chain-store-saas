package com.chainstore.marketing.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 命中的单个满减活动摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FullReductionHitDTO {

    /** 满减活动 ID。 */
    private long activityId;

    /** 活动名称。 */
    private String activityName;

    /** 命中阶梯门槛，单位分。 */
    private long thresholdAmount;

    /** 实际减免金额，单位分（不超过该组商品小计）。 */
    private long discountAmount;
}
