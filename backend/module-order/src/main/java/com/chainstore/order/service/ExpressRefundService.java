package com.chainstore.order.service;

public interface ExpressRefundService {

    void reconcileAfterRefund(long shopId, long locationId, long customerId);
}
