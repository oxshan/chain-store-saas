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

/** 商户后台店铺级订单完整详情。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantOrderDetailRspDTO {

    private Long shopOrderId;
    private Long payOrderId;
    private String orderNo;
    private OrderStatus status;
    private String statusEx;
    private String reverseStatus;
    private String fulfillmentType;
    private Long locationId;
    private String locationName;
    private Long pickupLocationId;
    private String pickupLocationName;
    private String pickupLocationAddress;
    private String pickupLocationPhone;
    private Long customerId;
    private String customerNickname;
    private String customerMaskedPhone;
    private Integer quantity;
    private Long goodsAmount;
    private Long promotionAmount;
    private Integer pointsUsed;
    private Long pointsAmount;
    private Long freightAmount;
    private Long payAmount;
    private OrderPromotionSummaryRspDTO promotionSummary;
    private LocalDate pickupDate;
    private LocalTime pickupSlotStart;
    private LocalTime pickupSlotEnd;
    private boolean pickupOverdue;
    private LocalDate expectedShipDate;
    private String buyerRemark;
    private String sellerRemark;
    private String receiveType;
    private String cancelReason;
    private LocalDateTime createdAt;
    private LocalDateTime payTime;
    private LocalDateTime shipTime;
    private LocalDateTime receiveTime;
    private LocalDateTime completeTime;
    private LocalDateTime cancelTime;
    private LocalDateTime expiredAt;
    private OrderAddressRspDTO shippingAddress;
    private OrderPickupSummaryRspDTO pickupCode;
    private List<OrderItemSummaryRspDTO> items;
    private List<OrderShipmentDetailRspDTO> shipments;
    private List<OrderOperateLogRspDTO> operateLogs;
}
