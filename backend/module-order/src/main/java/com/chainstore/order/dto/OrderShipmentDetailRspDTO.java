package com.chainstore.order.dto;

import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单详情中的包裹及物流摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderShipmentDetailRspDTO {

    private Long shipmentId;
    private Integer packageSeq;
    private String companyCode;
    private String companyName;
    private String waybillNo;
    private Long shippedBy;
    private LocalDateTime shippedAt;
    private String trackState;
    private String trackStateName;
    private LocalDateTime lastTrackAt;
    private LocalDateTime signedAt;
    private List<OrderShipmentItemRspDTO> items;
}
