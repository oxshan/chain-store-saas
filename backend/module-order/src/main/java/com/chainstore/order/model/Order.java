package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderLevel;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(onlyExplicitlyIncluded = true)
@TableName("ord_order")
public class Order extends MerchantEntity {

    private String orderNo;
    private OrderLevel level;
    private Long parentOrderId;
    private Long payOrderId;
    private Long customerId;
    private Long memberId;
    private Long locationId;
    private Long pickupLocationId;
    private String fulfillmentType;
    private Long productId;
    private Long skuId;
    private Long hqProductId;
    private Long hqSkuId;
    private Long snapshotId;
    private Integer quantity;
    private Long goodsAmount;
    private Long promotionAmount;
    private Integer pointsUsed;
    private Long pointsAmount;
    private Long freightAmount;
    private Long payAmount;
    private String promotionDetail;
    private OrderStatus status;
    private String statusEx;
    private String reverseStatus;
    private Integer refundedQuantity;
    private Long refundedAmount;
    private LocalDateTime expiredAt;
    private LocalDate pickupDate;
    private LocalTime pickupSlotStart;
    private LocalTime pickupSlotEnd;
    private LocalDate expectedShipDate;
    private String buyerRemark;
    private String sellerRemark;
    private LocalDateTime payTime;
    private LocalDateTime shipTime;
    private LocalDateTime receiveTime;
    private LocalDateTime completeTime;
    private LocalDateTime cancelTime;
    private String receiveType;
    private String cancelReason;
    private Boolean visible;
    private String platformType;
    private String source;
    private String extra;
    private Integer version;
}
