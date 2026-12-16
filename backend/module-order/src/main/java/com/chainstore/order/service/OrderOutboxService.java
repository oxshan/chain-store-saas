package com.chainstore.order.service;

public interface OrderOutboxService {

    boolean registerUnpaidTimeout(long payOrderId);

    boolean registerPaid(long payOrderId);
}
