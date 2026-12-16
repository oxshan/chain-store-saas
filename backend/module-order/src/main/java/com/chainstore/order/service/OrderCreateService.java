package com.chainstore.order.service;

import com.chainstore.order.dto.OrderCreateReqDTO;
import com.chainstore.order.dto.OrderCreateRspDTO;

public interface OrderCreateService {

    OrderCreateRspDTO create(String shopCode, long customerId, OrderCreateReqDTO request);
}
