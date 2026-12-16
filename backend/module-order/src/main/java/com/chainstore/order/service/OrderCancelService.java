package com.chainstore.order.service;

public interface OrderCancelService {

    void cancelByBuyer(String shopCode, long payOrderId, long customerId);
}
