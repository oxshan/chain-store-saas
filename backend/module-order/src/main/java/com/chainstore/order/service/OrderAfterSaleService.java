package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleReviewBO;

public interface OrderAfterSaleService {

    AfterSaleReviewBO lockAndReview(long shopId, long locationId, long customerId);

    AfterSaleReviewBO synchronize(long shopId, long locationId, long customerId);
}
