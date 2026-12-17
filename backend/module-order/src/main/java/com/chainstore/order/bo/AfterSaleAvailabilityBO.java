package com.chainstore.order.bo;

import lombok.Data;

@Data
public class AfterSaleAvailabilityBO {
    private final int unfulfilledRemaining;
    private final int fulfilledRemaining;
    private final boolean pending;
    private final boolean pickupHandlingUndecided;

    public int getRefundOnlyQuantity() {
        return pending ? 0 : unfulfilledRemaining;
    }

    public int getReturnRefundQuantity() {
        return pending || pickupHandlingUndecided ? 0 : fulfilledRemaining;
    }
}
