package com.chainstore.order.convert;

import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.order.dto.ReturnShipmentRspDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;

public final class ReturnShipmentConvert {

    private ReturnShipmentConvert() {
    }

    public static ReturnShipmentRspDTO response(ShipmentDTO shipment) {
        return ReturnShipmentRspDTO.builder().afterSaleId(shipment.getAfterSaleId())
                .status(AfterSaleStatus.PENDING_RECEIVE).shipmentId(shipment.getId())
                .companyCode(shipment.getCompanyCode()).waybillNo(shipment.getWaybillNo()).build();
    }

    public static OrderOperateLog log(AfterSale sale, long id, long customerId, LocalDateTime now) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(id);
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType("RETURN_SHIPMENT");
        log.setOperatorType("CUSTOMER");
        log.setOperatorId(customerId);
        log.setFromContent("{\"afterSaleId\":\"" + sale.getId() + "\",\"status\":\"PENDING_RETURN\"}");
        log.setToContent("{\"afterSaleId\":\"" + sale.getId() + "\",\"status\":\"PENDING_RECEIVE\"}");
        log.setCreatedAt(now);
        log.setCreatedBy(customerId);
        return log;
    }
}
