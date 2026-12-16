package com.chainstore.order.service.impl;

import java.util.Map;

record RefundAllocation(Map<Long, RefundShare> items, Long freightAmount, Long refundAmount) {

    RefundAllocation {
        items = Map.copyOf(items);
    }
}
