package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleEligibilityBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;

public interface AfterSaleEligibilityService {

    AfterSaleEligibilityBO inspect(long shopId, long customerId);

    AfterSaleEligibilityBO check(long shopId, long customerId, AfterSaleType type, List<AfterSaleSelectionBO> items);
}
