package com.chainstore.fulfillment.dto;

import com.chainstore.fulfillment.api.ShipmentType;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 包裹物流状态摘要与轨迹列表响应 DTO。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentTraceSummaryRspDTO {

    private Long shipmentId;
    private Long shopOrderId;
    private ShipmentType shipmentType;
    private Integer packageSeq;
    private String companyCode;
    private String companyName;
    private String waybillNo;
    private Boolean trackSubscribed;
    private String trackState;
    private String trackBasicState;
    private String trackStateName;
    private Boolean abnormal;
    private LocalDateTime lastTrackAt;
    private LocalDateTime signedAt;
    private List<ShipmentTraceNodeRspDTO> traces;
}
