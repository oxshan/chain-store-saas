package com.chainstore.order.bo;

import lombok.Data;

@Data
public class AfterSaleReceiptBO {
    private final Long payOrderId;
    private final Long afterSaleId;
    private final Long refundAmount;
    private final boolean initiateRefund;

    public boolean requiresChannelRefund() {
        return initiateRefund && refundAmount > 0;
    }
}
