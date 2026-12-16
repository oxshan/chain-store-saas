package com.chainstore.order.bo;

import lombok.Data;

@Data
public class AfterSaleProgressBO {
    private final int refundedQuantity;
    private final long refundedAmount;
    private final int refundedPoints;
    private final int pendingQuantity;
    private final long pendingAmount;
    private final int pendingPoints;

    public String reverseStatus(int quantity) {
        if (pendingQuantity > 0) {
            return "IN_PROGRESS";
        }
        if (refundedQuantity == 0) {
            return "NONE";
        }
        return refundedQuantity == quantity ? "REFUNDED" : "PARTIAL_REFUNDED";
    }
}
