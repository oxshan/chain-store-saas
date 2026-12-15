package com.chainstore.store.service.impl;

import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.InventoryModeLocked;
import com.chainstore.platform.api.InventoryModeLockedListener;
import com.chainstore.platform.api.ShopSetupStoreProvider;
import com.chainstore.platform.api.ShopSetupStoreSnapshot;
import com.chainstore.store.internal.Location;
import com.chainstore.store.mapper.ShopSetupLocationMapper;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 为开店初始化引导提供门店 / 总部仓进度快照，并在连锁商户锁定共享库存模式时自动创建默认总部仓。
 */
@Service
public class ShopSetupStoreProviderImpl implements ShopSetupStoreProvider, InventoryModeLockedListener {

    private static final String DEFAULT_HQ_CODE = "HQ01";
    private static final String FALLBACK_HQ_CODE_PREFIX = "HQW";
    private static final String DEFAULT_HQ_NAME = "总部仓";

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

    @Override
    @Transactional
    public void onInventoryModeLocked(InventoryModeLocked event) {
        if (event.inventoryMode() != InventoryMode.SHARED) {
            return;
        }
        if (locationMapper.countActiveHqWarehouses() > 0) {
            return;
        }
        String code = allocateHqCode();
        Location warehouse = new Location();
        warehouse.setType("WAREHOUSE");
        warehouse.setHqWarehouse(true);
        warehouse.setName(DEFAULT_HQ_NAME);
        warehouse.setCode(code);
        warehouse.setPickupEnabled(false);
        warehouse.setStatus("ACTIVE");
        try {
            locationMapper.insert(warehouse);
        } catch (DuplicateKeyException ignored) {
            // 并发锁定场景下唯一索引兜底，总部仓已由另一事务创建
        }
    }

    private String allocateHqCode() {
        if (locationMapper.countByCode(DEFAULT_HQ_CODE) == 0) {
            return DEFAULT_HQ_CODE;
        }
        for (int i = 1; i <= 99; i++) {
            String candidate = FALLBACK_HQ_CODE_PREFIX + String.format("%02d", i);
            if (locationMapper.countByCode(candidate) == 0) {
                return candidate;
            }
        }
        return DEFAULT_HQ_CODE;
    }
}
