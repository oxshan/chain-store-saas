package com.chainstore.fulfillment.convert;

import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.TrackStates;
import com.chainstore.fulfillment.api.dto.ShipmentTraceNodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.fulfillment.dto.ShipmentTraceNodeRspDTO;
import com.chainstore.fulfillment.dto.ShipmentTraceSummaryRspDTO;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentTrace;
import java.util.List;

/** 物流轨迹实体、跨模块 DTO 与接口响应 DTO 转换器。 */
public final class ShipmentTraceConvert {

    private ShipmentTraceConvert() {
    }

    public static ShipmentTraceNodeDTO toNodeDto(ShipmentTrace trace) {
        if (trace == null) {
            return null;
        }
        return ShipmentTraceNodeDTO.builder()
                .id(trace.getId())
                .traceTime(trace.getTraceTime())
                .context(trace.getContext())
                .state(trace.getState())
                .areaName(trace.getAreaName())
                .build();
    }

    public static ShipmentTraceSummaryDTO toSummaryDto(
            Shipment shipment, String companyName, List<ShipmentTrace> traces) {
        if (shipment == null) {
            return null;
        }
        List<ShipmentTraceNodeDTO> nodeDtos = traces == null
                ? List.of()
                : traces.stream().map(ShipmentTraceConvert::toNodeDto).toList();
        return ShipmentTraceSummaryDTO.builder()
                .shipmentId(shipment.getId())
                .shopOrderId(shipment.getShopOrderId())
                .shipmentType(shipment.getShipmentType() == null
                        ? null
                        : ShipmentType.valueOf(shipment.getShipmentType()))
                .packageSeq(shipment.getPackageSeq())
                .companyCode(shipment.getCompanyCode())
                .companyName(companyName)
                .waybillNo(shipment.getWaybillNo())
                .trackSubscribed(shipment.getTrackSubscribed())
                .trackState(shipment.getTrackState())
                .trackBasicState(TrackStates.basicOf(shipment.getTrackState()))
                .trackStateName(shipment.getTrackStateName())
                .abnormal(TrackStates.isAbnormal(shipment.getTrackState()))
                .lastTrackAt(shipment.getLastTrackAt())
                .signedAt(shipment.getSignedAt())
                .traces(nodeDtos)
                .build();
    }

    public static ShipmentTraceNodeRspDTO toNodeRsp(ShipmentTraceNodeDTO dto) {
        if (dto == null) {
            return null;
        }
        return ShipmentTraceNodeRspDTO.builder()
                .id(dto.getId())
                .traceTime(dto.getTraceTime())
                .context(dto.getContext())
                .state(dto.getState())
                .areaName(dto.getAreaName())
                .build();
    }

    public static ShipmentTraceSummaryRspDTO toSummaryRsp(ShipmentTraceSummaryDTO dto) {
        if (dto == null) {
            return null;
        }
        List<ShipmentTraceNodeRspDTO> nodes = dto.getTraces() == null
                ? List.of()
                : dto.getTraces().stream().map(ShipmentTraceConvert::toNodeRsp).toList();
        return ShipmentTraceSummaryRspDTO.builder()
                .shipmentId(dto.getShipmentId())
                .shopOrderId(dto.getShopOrderId())
                .shipmentType(dto.getShipmentType())
                .packageSeq(dto.getPackageSeq())
                .companyCode(dto.getCompanyCode())
                .companyName(dto.getCompanyName())
                .waybillNo(dto.getWaybillNo())
                .trackSubscribed(dto.getTrackSubscribed())
                .trackState(dto.getTrackState())
                .trackBasicState(dto.getTrackBasicState())
                .trackStateName(dto.getTrackStateName())
                .abnormal(dto.getAbnormal())
                .lastTrackAt(dto.getLastTrackAt())
                .signedAt(dto.getSignedAt())
                .traces(nodes)
                .build();
    }
}
