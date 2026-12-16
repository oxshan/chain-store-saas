package com.chainstore.order.api.event;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderPaidEvent {

    public static final String TOPIC = "order-paid";

    private Long merchantId;
    private Long payOrderId;
    private String payOrderNo;
    private LocalDateTime paidAt;
}
