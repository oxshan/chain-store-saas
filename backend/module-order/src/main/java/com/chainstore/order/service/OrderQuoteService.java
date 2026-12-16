package com.chainstore.order.service;

import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import java.util.List;

public interface OrderQuoteService {
    OrderQuoteBO quote(long customerId, OrderPreviewReqDTO request, List<CheckoutItemBO> items);
}
