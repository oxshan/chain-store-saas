package com.chainstore.fulfillment.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建发货包裹时的单条商品明细命令。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentItemCmd {

    private Long itemOrderId;
    private Integer quantity;
}
