package com.chainstore.fulfillment.api.event;

import com.chainstore.fulfillment.api.ShipmentType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 包裹创建领域事件（供订单模块写入 outbox、物流轨迹模块订阅运单）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentCreatedEvent {

    public static final String TOPIC = "shipment-created";

    private Long merchantId;
    private Long shipmentId;
    private Long shopOrderId;
    private ShipmentType shipmentType;
    private String companyCode;
    private String waybillNo;
}
