package com.chainstore.product.bo;

import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 某个门店实际售卖的一个商品：共享库存模式是总部商品本身（{@code product == hq}），独立库存模式是门店副本。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SellableProductBO {

    /** 实际售卖的商品 */
    private Product product;
    /** 总部商品（共享库存模式同 product） */
    private Product hq;
    /** 实际售卖商品的全部 SKU（含停用的），按设置顺序 */
    @Builder.Default
    private List<Sku> skus = new ArrayList<>();
    /** 实际售卖商品的加购项 */
    @Builder.Default
    private List<Option> options = new ArrayList<>();

    /** 商品层面能否购买：总部上架 且 本身上架（副本的上下架）。 */
    public boolean productOnSale() {
        return hq.getStatus() == ProductStatus.ON_SALE && product.getStatus() == ProductStatus.ON_SALE;
    }

    /** 顾客能买：商品层面在售且至少一个 ACTIVE 的 SKU。 */
    public boolean onSale() {
        return productOnSale() && skus.stream().anyMatch(s -> s.getStatus() == SkuStatus.ACTIVE);
    }

    /** 某个 SKU 能否购买。 */
    public boolean skuOnSale(Sku sku) {
        return productOnSale() && sku.getStatus() == SkuStatus.ACTIVE;
    }

    /** 在售 SKU 中售价最低的一个；没有时为 null。 */
    public Sku cheapestActiveSku() {
        Sku best = null;
        for (Sku sku : skus) {
            if (sku.getStatus() == SkuStatus.ACTIVE && (best == null || sku.getPrice() < best.getPrice())) {
                best = sku;
            }
        }
        return best;
    }
}
