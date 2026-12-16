package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderPreviewCouponRspDTO {
    @Schema(type = "string")
    private Long memberCouponId;
    @Schema(type = "string")
    private Long templateId;
    private String name;
    @Schema(allowableValues = {"AMOUNT_OFF", "DISCOUNT"})
    private String type;
    private Long thresholdAmount;
    @Schema(nullable = true)
    private Long discountAmount;
    @Schema(nullable = true, description = "折扣百分比，85 表示八五折")
    private Integer discountRate;
    @Schema(nullable = true)
    private Long maxDiscountAmount;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private Boolean usable;
    private Long estimatedDiscountAmount;
    @Schema(nullable = true)
    private String unusableReason;
}
