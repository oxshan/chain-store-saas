package com.chainstore.payment.service;

/** 定时查单补偿服务（防回调丢包）。 */
public interface PaymentReconcileService {

    /** 扫描超时未回调的 CREATED 支付单并向渠道同步状态，返回本次处理条数。 */
    int reconcilePendingPayments();
}
