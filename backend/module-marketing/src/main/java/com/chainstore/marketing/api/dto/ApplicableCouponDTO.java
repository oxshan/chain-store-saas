package com.chainstore.marketing.api.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 下单页可选优惠券摘要（含可用性及预计抵扣额）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicableCouponDTO {

    private long memberCouponId;
    private long templateId;
    private String name;
    /** AMOUNT_OFF / DISCOUNT */
    private String type;
    private long thresholdAmount;
    private Long discountAmount;
    private Integer discountRate;
    private Long maxDiscountAmount;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private boolean usable;
    /** 预计抵扣金额，单位分（不可用时为 0）。 */
    private long estimatedDiscountAmount;
    /** 不可用原因（可用时为 null）。 */
    private String unusableReason;
}
