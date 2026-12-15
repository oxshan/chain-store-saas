package com.chainstore.product.service.impl;

import com.chainstore.platform.api.InventoryMode;
import com.chainstore.product.api.SellableSkusAddedListener;
import com.chainstore.product.api.event.LocationSku;
import com.chainstore.product.api.event.SellableSkusAdded;
import com.chainstore.product.model.Sku;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 发出 {@link SellableSkusAdded}（同一事务里同步通知所有实现，库存模块据此建 0 库存）。
 * 这里只处理共享库存模式下的总部 SKU：库存记在总部仓，还没有总部仓时不发；独立库存模式的副本 SKU 在下发 / 同步时发。
 */
@Component
class SellableSkuNotifier {

    private final ObjectProvider<SellableSkusAddedListener> listeners;
    private final ObjectProvider<StoreLocationApi> locations;
    private final InventoryModeResolver inventoryMode;

    SellableSkuNotifier(ObjectProvider<SellableSkusAddedListener> listeners, ObjectProvider<StoreLocationApi> locations,
            InventoryModeResolver inventoryMode) {
        this.listeners = listeners;
        this.locations = locations;
        this.inventoryMode = inventoryMode;
    }

    /** 新建总部商品或新增总部 SKU 后调用。 */
    void hqSkusAdded(long hqProductId, List<Sku> newSkus) {
        if (newSkus.isEmpty() || inventoryMode.current() != InventoryMode.SHARED) {
            return;
        }
        StoreLocationApi api = locations.getIfAvailable();
        Optional<LocationInfo> warehouse = api == null ? Optional.empty() : api.hqWarehouse();
        if (warehouse.isEmpty()) {
            return;
        }
        long locationId = warehouse.get().getId();
        List<LocationSku> rows = newSkus.stream()
                .map(s -> LocationSku.builder().locationId(locationId).hqSkuId(s.getId()).skuId(s.getId()).build())
                .toList();
        publish(SellableSkusAdded.builder().hqProductId(hqProductId).skus(rows).build());
    }

    void publish(SellableSkusAdded event) {
        if (event.getSkus().isEmpty()) {
            return;
        }
        listeners.orderedStream().forEach(listener -> listener.onSellableSkusAdded(event));
    }
}
