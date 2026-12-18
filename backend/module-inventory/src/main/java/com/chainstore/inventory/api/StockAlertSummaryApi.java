package com.chainstore.inventory.api;

import java.util.Collection;

/** 库存预警汇总（只读）。所有方法都在当前商户上下文里执行。 */
public interface StockAlertSummaryApi {

    /**
     * 统计指定库存点范围内的低库存预警 SKU 数。
     *
     * <p>口径与商户库存列表 {@code lowStockOnly=true} 完全一致：
     * {@code inv_sku_stock.deleted = 0 AND warn_threshold > 0 AND available <= warn_threshold}。
     *
     * @param locationIds 库存点 ID 集合；{@code null} 表示当前商户全部库存点；空集合返回 {@code 0}
     * @return 低库存预警 SKU 数量
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     */
    long countWarningStocks(Collection<Long> locationIds);
}
