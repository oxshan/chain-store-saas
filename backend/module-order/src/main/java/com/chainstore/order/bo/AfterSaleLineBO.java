package com.chainstore.order.bo;

import com.chainstore.order.model.AfterSaleItem;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AfterSaleLineBO extends AfterSaleItem {
    private String title;
    private String specText;
    private Long payAmount;
    private Integer pointsUsed;
    private Integer orderedQuantity;
}
