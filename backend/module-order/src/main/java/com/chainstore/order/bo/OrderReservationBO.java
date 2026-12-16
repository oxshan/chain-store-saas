package com.chainstore.order.bo;

import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.store.api.dto.PickupSlot;
import lombok.Builder;
import lombok.Data;
import lombok.NonNull;

@Data
@Builder
public class OrderReservationBO {
    @NonNull private final CheckoutBO checkout;
    @NonNull private final Long customerId;
    @NonNull private final Long memberId;
    @NonNull private final Long shopOrderId;
    @NonNull private final String shopOrderNo;
    @NonNull private final Long storeId;
    @NonNull private final OrderFulfillmentType fulfillmentType;
    private final PickupSlot pickupSlot;
}
