package com.chainstore.order.dto;

import com.chainstore.order.enums.AfterSaleStatus;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ReturnShipmentRspDTO {

    private Long afterSaleId;
    private AfterSaleStatus status;
    private Long shipmentId;
    private String companyCode;
    private String waybillNo;
}
