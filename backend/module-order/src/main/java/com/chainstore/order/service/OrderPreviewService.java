package com.chainstore.order.service;

import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.dto.OrderPreviewRspDTO;

public interface OrderPreviewService {
    OrderPreviewRspDTO preview(String shopCode, long customerId, OrderPreviewReqDTO request);
}
