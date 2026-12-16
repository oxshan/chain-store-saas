package com.chainstore.order.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户端订单详情中的核销码脱敏摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderPickupSummaryRspDTO {

    private Long pickupCodeId;
    private String maskedCode;
    private String status;
    private Long verifiedBy;
    private LocalDateTime verifiedAt;
}
