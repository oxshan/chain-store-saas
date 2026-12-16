package com.chainstore.order.bo;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Builder;
import lombok.Data;
import lombok.ToString;

@Data
@Builder(toBuilder = true)
@ToString(onlyExplicitlyIncluded = true)
public class OrderCreationBO {
    private final Long payOrderId;
    private final String payOrderNo;
    private final Long shopOrderId;
    private final String shopOrderNo;
    private final Long customerId;
    private final Long memberId;
    private final Long storeId;
    private final LocalDateTime createdAt;
    private final LocalDateTime expiredAt;
    private final OrderFulfillmentType fulfillmentType;
    private final LocalDate pickupDate;
    private final LocalTime pickupSlotStart;
    private final LocalTime pickupSlotEnd;
    private final CustomerAddressSnapshotDTO shippingAddress;
    private final String buyerRemark;
    private final CheckoutBO checkout;
}
