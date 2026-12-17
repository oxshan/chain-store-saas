package com.chainstore.order.bo;

import com.chainstore.order.enums.AfterSaleStatus;
import lombok.Data;

@Data
public class AfterSaleApplicationBO {
    private final Long afterSaleId;
    private final String afterSaleNo;
    private final Long payOrderId;
    private final AfterSaleStatus status;
    private final Long refundAmount;
    private final int refundPoints;
    private final boolean initiateRefund;
}
