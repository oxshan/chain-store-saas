package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单商品快照明细摘要（含已发数量与剩余可发数量）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItemSummaryRspDTO {

    private Long itemOrderId;
    private Long productId;
    private Long skuId;
    private String title;
    private String imageKey;
    private String imageUrl;
    private String specText;
    private Integer quantity;
    private Integer shippedQty;
    private Integer remainingShipQty;
    private Long unitPrice;
    private Long originalPrice;
    private Long goodsAmount;
    private Long promotionAmount;
    private Long pointsAmount;
    private Long payAmount;
    private OrderStatus status;
    private String statusEx;
}
