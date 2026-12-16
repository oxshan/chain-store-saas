package com.chainstore.fulfillment.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单商品明细累计已发货数量聚合结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ItemShippedQtyBO {

    private Long itemOrderId;
    private Integer quantity;
}
