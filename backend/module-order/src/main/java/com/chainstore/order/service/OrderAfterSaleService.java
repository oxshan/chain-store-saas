package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.model.Order;
import java.util.List;
import java.util.Map;

public interface OrderAfterSaleService {

    Map<Long, Integer> lockFulfillmentReservations(Order lockedShop, List<Order> lockedItems, Map<Long, Integer> shipped);

    FulfillmentQuantitiesBO lockFulfillmentQuantities(Order lockedShop, List<Order> lockedItems,
                                                      Map<Long, Integer> shipped);

    AfterSaleReviewBO lockAndReview(long shopId, long locationId, long customerId);

    AfterSaleReviewBO synchronize(long shopId, long locationId, long customerId);
}
