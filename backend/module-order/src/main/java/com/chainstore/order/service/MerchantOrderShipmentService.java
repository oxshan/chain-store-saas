package com.chainstore.order.service;

import com.chainstore.order.dto.OrderShipmentCreateReqDTO;
import com.chainstore.order.dto.OrderShipmentRspDTO;

/** 商户后台分包/分次发货服务。 */
public interface MerchantOrderShipmentService {

    /** 为指定快递店铺单创建发货包裹，支持多次分包发货并防并发超发。 */
    OrderShipmentRspDTO createShipment(long shopOrderId, OrderShipmentCreateReqDTO request);
}
