package com.chainstore.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 核销预览中的单条商品明细。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupOrderItemRspDTO {

    private Long itemOrderId;
    private Long productId;
    private Long skuId;
    private String title;
    private String imageKey;
    private String specText;
    private Integer quantity;
    private Long unitPrice;
    private Long payAmount;
}
