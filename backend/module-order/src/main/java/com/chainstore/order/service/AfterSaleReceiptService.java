package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleReceiptBO;

public interface AfterSaleReceiptService {
    /**
     * 商户验货。调用方必须在 READ_COMMITTED 写事务中对首次意图登记退款，
     * 零现金走本地权益结算。登记失败须整体回滚，渠道调用在提交后进行。
     */
    AfterSaleReceiptBO confirmReceipt(long afterSaleId);
}
