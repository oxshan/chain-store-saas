package com.chainstore.marketing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "优惠券模板响应")
public class CouponTemplateRspDTO {

    private Long id;
    private String name;
    private String type;
    private Long thresholdAmount;
    private Long discountAmount;
    private Integer discountRate;
    private Long maxDiscountAmount;
    private String storeScope;
    private List<Long> storeIds;
    private String productScope;
    private List<Long> productIds;
    private String validType;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private Integer validDays;
    private Integer totalQty;
    private Integer issuedQty;
    private Integer perCustomerLimit;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
