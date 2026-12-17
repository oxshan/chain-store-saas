package com.chainstore.order.bo;

import java.util.List;
import lombok.Data;

@Data
public class RefundQuoteBO {
    private final List<RefundQuoteLineBO> items;
    private final Long freightAmount;
    private final Long refundAmount;
    private final int refundPoints;
}
