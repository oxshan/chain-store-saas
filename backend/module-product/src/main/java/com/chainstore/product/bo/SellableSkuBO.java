package com.chainstore.product.bo;

import com.chainstore.product.model.Sku;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 解析出的实际售卖 SKU 和它所属的商品。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SellableSkuBO {

    private Sku sku;
    private SellableProductBO product;
}
