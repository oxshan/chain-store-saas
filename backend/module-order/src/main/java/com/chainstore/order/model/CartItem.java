package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ord_cart_item")
public class CartItem extends MerchantEntity {

    private Long customerId;
    private Long hqProductId;
    private Long hqSkuId;
    private String optionsJson;
    private String optionsHash;
    private Integer qty;
    private Boolean selected;
}
