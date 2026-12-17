package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;

public interface RefundQuoteService {

    RefundQuoteBO quote(long shopId, long customerId, AfterSaleType type, List<AfterSaleSelectionBO> items);
}
