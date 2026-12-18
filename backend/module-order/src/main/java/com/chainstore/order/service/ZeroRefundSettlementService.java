package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleReceiptBO;

/** 在调用方 READ_COMMITTED 写事务中结算零实付订单。首次成功返回 true，已成功重放返回 false。 */
public interface ZeroRefundSettlementService {

    boolean settleApplication(long shopId, long locationId, long customerId, AfterSaleApplicationBO application);

    boolean settleReceipt(long shopId, long locationId, long customerId, AfterSaleReceiptBO receipt);
}
