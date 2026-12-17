package com.chainstore.order.bo;

import java.util.Map;
import lombok.Data;

@Data
public class AfterSaleEligibilityBO {
    private final AfterSaleReviewBO review;
    private final Map<Long, AfterSaleAvailabilityBO> items;
}
