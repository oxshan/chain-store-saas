package com.chainstore.order.service;

import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import java.time.LocalDateTime;

public interface OrderCheckoutService {
    CheckoutBO prepare(long customerId, OrderPreviewReqDTO request, LocalDateTime now);
}
