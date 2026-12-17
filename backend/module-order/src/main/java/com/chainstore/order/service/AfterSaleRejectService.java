package com.chainstore.order.service;

public interface AfterSaleRejectService {
    void reject(long id, String reason);

    void rejectReceipt(long id, String reason);
}
