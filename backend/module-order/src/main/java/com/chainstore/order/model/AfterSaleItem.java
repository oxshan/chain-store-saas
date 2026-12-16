package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(onlyExplicitlyIncluded = true)
@TableName("ord_after_sale_item")
public class AfterSaleItem extends MerchantEntity {

    private Long afterSaleId;
    private Long itemOrderId;
    private Integer quantity;
    private Long refundAmount;
    private Integer refundPoints;
}
