package com.chainstore.order.bo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CheckoutBO {
    private final Long stockLocationId;
    private final List<CheckoutItemBO> items;
    private final boolean fulfillmentConflict;
    private final OrderQuoteBO quote;
    private final LocalDateTime earliestPickupTime;
    private final LocalDate expectedShipDate;
}
