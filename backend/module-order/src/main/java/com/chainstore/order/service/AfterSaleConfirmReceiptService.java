package com.chainstore.order.service;

/**
 * 商户确认收货并触发退款的全链路编排服务：在独立 {@code READ_COMMITTED} 写事务中完成验货状态流转与零现金结算或退款单登记，
 * 事务提交后在无库锁状态下触发正现金渠道退款。
 */
public interface AfterSaleConfirmReceiptService {

    void confirmReceipt(long afterSaleId);
}
