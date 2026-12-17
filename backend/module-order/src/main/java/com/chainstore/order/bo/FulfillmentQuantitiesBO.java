package com.chainstore.order.bo;

import java.util.Map;
import lombok.Data;

@Data
public class FulfillmentQuantitiesBO {
    private final Map<Long, Integer> reserved;
    private final Map<Long, Integer> refundedOnly;

    public int required(long itemId, int quantity) {
        return quantity - refundedOnly.getOrDefault(itemId, 0);
    }
}
