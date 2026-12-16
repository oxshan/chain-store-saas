package com.chainstore.payment.service;

import com.chainstore.payment.enums.RefundStatus;

public interface AfterSaleRefundExecutionService {

    RefundStatus execute(String refundNo, long payOrderId, long afterSaleId, long amount);

    RefundStatus reconcile(String refundNo, long payOrderId, long afterSaleId, long amount);
}
