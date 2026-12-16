package com.chainstore.order.service;

import com.chainstore.order.dto.ReturnShipmentReqDTO;
import com.chainstore.order.dto.ReturnShipmentRspDTO;

public interface ReturnShipmentService {

    ReturnShipmentRspDTO register(String shopCode, long customerId, long afterSaleId, ReturnShipmentReqDTO request);
}
