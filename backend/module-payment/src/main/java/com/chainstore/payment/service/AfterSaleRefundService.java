package com.chainstore.payment.service;

public interface AfterSaleRefundService {

    String register(Long payOrderId, Long afterSaleId, Long amount);
}
