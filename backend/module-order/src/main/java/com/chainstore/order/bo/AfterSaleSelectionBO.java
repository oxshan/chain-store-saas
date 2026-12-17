package com.chainstore.order.bo;

import lombok.Data;

@Data
public class AfterSaleSelectionBO {
    private final Long itemOrderId;
    private final Integer quantity;
}
