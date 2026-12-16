package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.fulfillment.convert.ShipmentTraceConvert;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.mapper.ShipmentTraceMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentTrace;
import com.chainstore.fulfillment.service.ShipmentTraceIngestionService;
import com.chainstore.fulfillment.service.ShipmentTraceService;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 包裹物流轨迹查询与实时补查服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentTraceServiceImpl implements ShipmentTraceService {

    private final ShipmentMapper shipmentMapper;
    private final ShipmentTraceMapper shipmentTraceMapper;
    private final LogisticsCompanyQueryMapper logisticsCompanyQueryMapper;
    private final LogisticsTracker logisticsTracker;
    private final ShipmentTraceIngestionService ingestionService;

    @Override
    public ShipmentTraceSummaryDTO getTracesByShipmentId(long shipmentId) {
        Shipment shipment = requireShipment(shipmentId);
        return buildSummary(shipment);
    }

    @Override
    public ShipmentTraceSummaryDTO refreshAndListTraces(long shipmentId) {
        Shipment shipment = requireShipment(shipmentId);
        LogisticsCompany company = logisticsCompanyQueryMapper.selectByCode(shipment.getCompanyCode());
        if (company != null && company.getProviderCode() != null && !company.getProviderCode().isBlank()) {
            try {
                Optional<TrackResult> liveResult = logisticsTracker.query(
                        company.getProviderCode(), shipment.getWaybillNo(), null);
                liveResult.ifPresent(result -> ingestionService.applyTrackResult(shipment.getId(), result));
            } catch (LogisticsTrackException e) {
                log.warn("实时补查物流轨迹失败，降级返回已入库轨迹: shipmentId={} err={}",
                        shipmentId, e.getMessage());
            }
        }
        Shipment refreshed = shipmentMapper.selectById(shipmentId);
        return buildSummary(refreshed == null ? shipment : refreshed, company);
    }

    private Shipment requireShipment(long shipmentId) {
        Shipment shipment = shipmentMapper.selectById(shipmentId);
        if (shipment == null) {
            throw new BizException(FulfillmentErrorCode.SHIPMENT_NOT_FOUND);
        }
        return shipment;
    }

    private ShipmentTraceSummaryDTO buildSummary(Shipment shipment) {
        LogisticsCompany company = logisticsCompanyQueryMapper.selectByCode(shipment.getCompanyCode());
        return buildSummary(shipment, company);
    }

    private ShipmentTraceSummaryDTO buildSummary(Shipment shipment, LogisticsCompany company) {
        List<ShipmentTrace> traces = shipmentTraceMapper.selectByShipmentId(shipment.getId());
        String companyName = company == null ? null : company.getName();
        return ShipmentTraceConvert.toSummaryDto(shipment, companyName, traces);
    }
}
