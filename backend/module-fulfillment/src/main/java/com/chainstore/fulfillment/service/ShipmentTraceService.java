package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;

/** 包裹物流轨迹查询与实时补查服务。 */
public interface ShipmentTraceService {

    ShipmentTraceSummaryDTO getTracesByShipmentId(long shipmentId);

    ShipmentTraceSummaryDTO refreshAndListTraces(long shipmentId);
}
