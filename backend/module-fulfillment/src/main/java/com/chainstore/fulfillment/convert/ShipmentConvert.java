package com.chainstore.fulfillment.convert;

import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentItem;
import java.util.List;

/** 包裹与包裹明细转换器。 */
public final class ShipmentConvert {

    private ShipmentConvert() {
    }

    public static ShipmentItemDTO toItemDto(ShipmentItem item) {
        if (item == null) {
            return null;
        }
        return ShipmentItemDTO.builder()
                .id(item.getId())
                .shipmentId(item.getShipmentId())
                .itemOrderId(item.getItemOrderId())
                .quantity(item.getQuantity())
                .build();
    }

    public static ShipmentDTO toDto(Shipment shipment, String companyName, List<ShipmentItem> items) {
        if (shipment == null) {
            return null;
        }
        List<ShipmentItemDTO> itemDtos = items == null
                ? List.of()
                : items.stream().map(ShipmentConvert::toItemDto).toList();
        return ShipmentDTO.builder()
                .id(shipment.getId())
                .shopOrderId(shipment.getShopOrderId())
                .shipmentType(shipment.getShipmentType() == null ? null : ShipmentType.valueOf(shipment.getShipmentType()))
                .afterSaleId(shipment.getAfterSaleId())
                .packageSeq(shipment.getPackageSeq())
                .companyCode(shipment.getCompanyCode())
                .companyName(companyName)
                .waybillNo(shipment.getWaybillNo())
                .shippedBy(shipment.getShippedBy())
                .shippedAt(shipment.getShippedAt())
                .trackSubscribed(shipment.getTrackSubscribed())
                .trackState(shipment.getTrackState())
                .trackStateName(shipment.getTrackStateName())
                .lastTrackAt(shipment.getLastTrackAt())
                .signedAt(shipment.getSignedAt())
                .items(itemDtos)
                .build();
    }
}
