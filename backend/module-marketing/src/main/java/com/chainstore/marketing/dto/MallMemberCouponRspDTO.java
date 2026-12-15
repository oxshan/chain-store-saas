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
@Schema(description = "C 端我的优惠券")
public class MallMemberCouponRspDTO {

    private Long id;
    private Long templateId;
    private String name;
    private String type;
    private Long thresholdAmount;
    private Long discountAmount;
    private Integer discountRate;
    private Long maxDiscountAmount;
    private String storeScope;
    private String productScope;
    @Schema(description = "展示状态：UNUSED / USED / EXPIRED / LOCKED")
    private String status;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private LocalDateTime usedAt;
    private LocalDateTime claimedAt;
}
