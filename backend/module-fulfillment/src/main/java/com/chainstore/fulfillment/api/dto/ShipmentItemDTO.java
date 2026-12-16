package com.chainstore.fulfillment.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 包裹商品明细 DTO。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentItemDTO {

    private Long id;
    private Long shipmentId;
    private Long itemOrderId;
    private Integer quantity;
}
