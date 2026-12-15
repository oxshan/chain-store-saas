package com.chainstore.store.service.impl;

import com.chainstore.platform.api.ShopSetupStoreProvider;
import com.chainstore.platform.api.ShopSetupStoreSnapshot;
import com.chainstore.store.mapper.ShopSetupLocationMapper;
import com.chainstore.store.model.Location;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 为开店初始化引导提供门店 / 总部仓进度快照。
 * 共享库存模式锁定时的总部仓创建由 {@link StoreMerchantLifecycleServiceImpl} 统一处理。
 */
@Service
public class ShopSetupStoreProviderImpl implements ShopSetupStoreProvider {

    private final ShopSetupLocationMapper locationMapper;

    public ShopSetupStoreProviderImpl(ShopSetupLocationMapper locationMapper) {
        this.locationMapper = locationMapper;
    }

    @Override
    public ShopSetupStoreSnapshot currentSnapshot() {
        List<Location> stores = locationMapper.selectActiveStoresOrderByCode();
        boolean hasHqWarehouse = locationMapper.countActiveHqWarehouses() > 0;
        Location primary = stores.isEmpty() ? null : stores.getFirst();
        boolean profileCompleted = primary != null
                && primary.getAddress() != null && !primary.getAddress().isBlank()
                && primary.getBusinessHours() != null && !primary.getBusinessHours().isBlank();
        return new ShopSetupStoreSnapshot(
                stores.size(),
                hasHqWarehouse,
                primary == null ? null : primary.getId(),
                primary == null ? null : primary.getName(),
                primary == null ? null : primary.getPhone(),
                primary == null ? null : primary.getAddress(),
                profileCompleted);
    }
}
