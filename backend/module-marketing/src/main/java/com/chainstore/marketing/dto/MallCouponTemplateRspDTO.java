package com.chainstore.marketing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "C 端领券中心可领优惠券")
public class MallCouponTemplateRspDTO {

    private Long id;
    private String name;
    private String type;
    private Long thresholdAmount;
    private Long discountAmount;
    private Integer discountRate;
    private Long maxDiscountAmount;
    private String storeScope;
    private String productScope;
    private String validType;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private Integer validDays;
    private Integer totalQty;
    private Integer issuedQty;
    private Integer perCustomerLimit;
    @Schema(description = "当前顾客已领张数（未登录时为 0）")
    private Integer claimedCount;
    @Schema(description = "当前顾客是否仍可领取（未登录时按库存判断）")
    private Boolean claimable;
}
