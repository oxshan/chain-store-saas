package com.chainstore.product.api.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * {@link SellableSkusAdded} 的一行：某个库存点上新增的一个可售 SKU。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LocationSku {

    /** 记库存的库存点：独立库存为分店，共享库存为总部仓 */
    private Long locationId;

    /** 总部 SKU ID */
    private Long hqSkuId;

    /** 该库存点实际售卖的 SKU ID（副本 SKU；共享库存模式同 {@code hqSkuId}），库存按它记账 */
    private Long skuId;
}
