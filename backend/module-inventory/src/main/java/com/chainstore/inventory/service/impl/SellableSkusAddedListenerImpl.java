package com.chainstore.inventory.service.impl;

import com.chainstore.inventory.api.StockApi;
import com.chainstore.product.api.SellableSkusAddedListener;
import com.chainstore.product.api.event.LocationSku;
import com.chainstore.product.api.event.SellableSkusAdded;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 监听商品模块新增可售 SKU 事件，按库存点分组初始化 0 库存（不重置已有库存，不写流水）。
 */
@Component
public class SellableSkusAddedListenerImpl implements SellableSkusAddedListener {

    private final StockApi stockApi;

    public SellableSkusAddedListenerImpl(StockApi stockApi) {
        this.stockApi = stockApi;
    }

    @Override
    public void onSellableSkusAdded(SellableSkusAdded event) {
        if (event == null || event.getSkus() == null || event.getSkus().isEmpty()) {
            return;
        }
        Map<Long, Set<Long>> byLocation = new LinkedHashMap<>();
        for (LocationSku item : event.getSkus()) {
            if (item == null || item.getLocationId() == null || item.getSkuId() == null) {
                continue;
            }
            byLocation.computeIfAbsent(item.getLocationId(), k -> new LinkedHashSet<>()).add(item.getSkuId());
        }
        for (Map.Entry<Long, Set<Long>> entry : byLocation.entrySet()) {
            stockApi.initZero(entry.getKey(), entry.getValue());
        }
    }
}
