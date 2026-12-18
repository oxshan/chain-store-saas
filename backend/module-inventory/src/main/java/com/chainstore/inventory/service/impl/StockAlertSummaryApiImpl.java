package com.chainstore.inventory.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockAlertSummaryApi;
import com.chainstore.inventory.mapper.StockAlertSummaryMapper;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link StockAlertSummaryApi} 实现：与库存列表 {@code lowStockOnly=true} 共用完全一致的预警口径。 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockAlertSummaryApiImpl implements StockAlertSummaryApi {

    private final StockAlertSummaryMapper stockAlertSummaryMapper;

    @Override
    public long countWarningStocks(Collection<Long> locationIds) {
        MerchantContext.require();
        if (locationIds == null) {
            return stockAlertSummaryMapper.countWarningStocks(null);
        }
        Set<Long> normalized = new LinkedHashSet<>();
        for (Long locationId : locationIds) {
            if (locationId != null) {
                normalized.add(locationId);
            }
        }
        if (normalized.isEmpty()) {
            return 0L;
        }
        return stockAlertSummaryMapper.countWarningStocks(normalized);
    }
}
