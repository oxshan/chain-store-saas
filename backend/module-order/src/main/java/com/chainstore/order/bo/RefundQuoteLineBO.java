package com.chainstore.order.bo;

import lombok.Data;

@Data
public class RefundQuoteLineBO {
    private final Long itemOrderId;
    private final int availableQuantity;
    private final int quantity;
    private final Long refundAmount;
    private final int refundPoints;
}
