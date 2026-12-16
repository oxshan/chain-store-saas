package com.chainstore.fulfillment.api.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建发货包裹命令。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateDeliveryShipmentCmd {

    private Long shopOrderId;
    private String companyCode;
    private String waybillNo;
    private Long shippedBy;
    private List<ShipmentItemCmd> items;
}
