package com.chainstore.payment.dto;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.payment.enums.PaymentPollState;
import com.chainstore.payment.enums.PaymentStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端支付结果查询响应（供 05d 收银台与 05c 支付结果页消费）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentStatusRspDTO {

    private PaymentPollState pollState;

    private Long payOrderId;

    private String payOrderNo;

    private Long shopOrderId;

    private String shopOrderNo;

    private OrderStatus orderStatus;

    /** 实付总额（分）。 */
    private Long payAmount;

    private LocalDateTime expiredAt;

    private LocalDateTime paidAt;

    private String fulfillmentType;

    private String pickupLocationName;

    private LocalDate pickupDate;

    private LocalTime pickupSlotStart;

    private LocalTime pickupSlotEnd;

    private LocalDate expectedShipDate;

    private PaymentStatus latestPaymentStatus;

    private String latestPayNo;
}
