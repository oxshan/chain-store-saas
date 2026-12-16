package com.chainstore.order.bo;

import com.chainstore.order.model.AfterSale;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AfterSaleRowBO extends AfterSale {
    private String orderNo;
    private Long freightAmount;
    private Long payAmount;
}
