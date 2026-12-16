package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端 H5 我的订单列表条目。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallOrderListItemRspDTO {

    private Long shopOrderId;
    private Long payOrderId;
    private String orderNo;
    private OrderStatus status;
    private String statusEx;
    private String fulfillmentType;
    private Long locationId;
    private String locationName;
    private Long pickupLocationId;
    private String pickupLocationName;
    private Integer quantity;
    private Long goodsAmount;
    private Long promotionAmount;
    private Long pointsAmount;
    private Long freightAmount;
    private Long payAmount;
    private LocalDate pickupDate;
    private LocalTime pickupSlotStart;
    private LocalTime pickupSlotEnd;
    private LocalDateTime createdAt;
    private LocalDateTime expiredAt;
    private List<OrderItemSummaryRspDTO> items;
}
