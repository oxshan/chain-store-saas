package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 包裹商品明细实体（{@code ful_shipment_item}）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_shipment_item")
public class ShipmentItem extends MerchantEntity {

    private Long shipmentId;
    private Long itemOrderId;
    private Integer quantity;
}
