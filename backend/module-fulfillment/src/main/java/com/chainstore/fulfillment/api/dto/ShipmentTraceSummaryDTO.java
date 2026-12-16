package com.chainstore.fulfillment.api.dto;

import com.chainstore.fulfillment.api.ShipmentType;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 包裹物流状态摘要与轨迹列表跨模块传输对象。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentTraceSummaryDTO {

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
    private List<ShipmentTraceNodeDTO> traces;
}
