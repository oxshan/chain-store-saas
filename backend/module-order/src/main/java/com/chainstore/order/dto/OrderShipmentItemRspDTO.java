package com.chainstore.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 发货包裹中的单条商品明细响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderShipmentItemRspDTO {

    private Long id;
    private Long itemOrderId;
    private Integer quantity;
}
