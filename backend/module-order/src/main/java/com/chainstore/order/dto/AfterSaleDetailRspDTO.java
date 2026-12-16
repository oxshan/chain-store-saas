package com.chainstore.order.dto;

import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.enums.AfterSaleEvent;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AfterSaleDetailRspDTO {
    private AfterSaleSummaryRspDTO summary;
    private String reason;
    private String description;
    private String rejectReason;
    private Long refundFreightAmount;
    private List<AfterSaleQueryItemRspDTO> items;
    private LocalDateTime reviewedAt;
    private LocalDateTime shippedAt;
    private LocalDateTime refundedAt;
    private List<AfterSaleEvent> allowedActions;
    private ShipmentTraceSummaryDTO returnShipment;
}
