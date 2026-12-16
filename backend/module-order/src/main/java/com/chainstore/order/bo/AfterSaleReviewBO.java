package com.chainstore.order.bo;

import java.util.Map;
import lombok.Data;

@Data
public class AfterSaleReviewBO {
    private final AfterSaleProgressBO shop;
    private final Map<Long, AfterSaleProgressBO> items;
    private final long refundedFreightAmount;
    private final long pendingFreightAmount;
}
