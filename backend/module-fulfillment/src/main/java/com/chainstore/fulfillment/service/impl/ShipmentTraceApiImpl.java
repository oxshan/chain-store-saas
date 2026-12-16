package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.api.ShipmentTraceApi;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.fulfillment.service.ShipmentTraceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 物流轨迹跨模块契约实现。 */
@Service
@RequiredArgsConstructor
public class ShipmentTraceApiImpl implements ShipmentTraceApi {

    private final ShipmentTraceService shipmentTraceService;

    @Override
    public ShipmentTraceSummaryDTO getTracesByShipmentId(long shipmentId) {
        return shipmentTraceService.getTracesByShipmentId(shipmentId);
    }

    @Override
    public ShipmentTraceSummaryDTO refreshAndListTraces(long shipmentId) {
        return shipmentTraceService.refreshAndListTraces(shipmentId);
    }
}
