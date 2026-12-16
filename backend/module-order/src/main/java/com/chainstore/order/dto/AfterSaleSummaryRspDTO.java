package com.chainstore.order.dto;

import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AfterSaleSummaryRspDTO {
    private Long id;
    private String afterSaleNo;
    private Long shopOrderId;
    private String orderNo;
    private Long locationId;
    private String locationName;
    private AfterSaleType type;
    private AfterSaleStatus status;
    private Long refundAmount;
    private Integer refundPoints;
    private LocalDateTime createdAt;
}
