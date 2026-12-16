package com.chainstore.fulfillment.api.dto;

import com.chainstore.fulfillment.api.ShipmentType;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 包裹跨模块传输对象。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentDTO {

    private Long id;
    private Long shopOrderId;
    private ShipmentType shipmentType;
    private Long afterSaleId;
    private Integer packageSeq;
    private String companyCode;
    private String companyName;
    private String waybillNo;
    private Long shippedBy;
    private LocalDateTime shippedAt;
    private Boolean trackSubscribed;
    private String trackState;
    private String trackStateName;
    private LocalDateTime lastTrackAt;
    private LocalDateTime signedAt;
    private List<ShipmentItemDTO> items;
}
