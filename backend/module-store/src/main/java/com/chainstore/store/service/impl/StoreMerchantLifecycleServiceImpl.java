package com.chainstore.store.service.impl;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.InventoryModeLocked;
import com.chainstore.platform.api.InventoryModeLockedListener;
import com.chainstore.platform.api.MerchantOpened;
import com.chainstore.platform.api.MerchantOpenedListener;
import com.chainstore.platform.api.PlanResource;
import com.chainstore.platform.api.PlanUsageProvider;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import com.chainstore.store.api.dto.RelationType;
import com.chainstore.store.mapper.BranchRelationMapper;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.model.BranchRelation;
import com.chainstore.store.model.Location;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商户生命周期回调与套餐用量提供：
 * <ul>
 *   <li>商户开通（单店模式）：自动创建默认门店与总分关系；</li>
 *   <li>库存模式锁定（共享库存模式）：自动创建唯一总部仓（{@code is_hq_warehouse=1}，不对顾客开放）与总分关系；</li>
 *   <li>套餐用量：统计当前商户的库存点总数（门店 + 仓库，含已停用）。</li>
 * </ul>
 */
@Service
public class StoreMerchantLifecycleServiceImpl
        implements MerchantOpenedListener, InventoryModeLockedListener, PlanUsageProvider {

    static final String DEFAULT_STORE_CODE = "S001";
    static final String HQ_WAREHOUSE_CODE = "HQ01";
    static final String HQ_WAREHOUSE_NAME = "总部仓";

    private final LocationMapper locations;
    private final BranchRelationMapper relations;
    private final Clock clock;

    public StoreMerchantLifecycleServiceImpl(LocationMapper locations, BranchRelationMapper relations, Clock clock) {
        this.locations = locations;
        this.relations = relations;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void onMerchantOpened(MerchantOpened event) {
        if (event.businessMode() != BusinessMode.SINGLE) {
            return;
        }
        if (locations.selectByCode(DEFAULT_STORE_CODE) != null) {
            return;
        }
        Location store = new Location();
        store.setType(LocationType.STORE.name());
        store.setHqWarehouse(false);
        store.setName(event.shopName());
        store.setCode(DEFAULT_STORE_CODE);
        store.setPhone(event.ownerPhone());
        store.setPickupEnabled(true);
        store.setStatus(LocationStatus.ACTIVE.name());
        locations.insert(store);

        insertDirectRelation(store.getId());
    }

    @Override
    @Transactional
    public void onInventoryModeLocked(InventoryModeLocked event) {
        if (event.inventoryMode() != InventoryMode.SHARED) {
            return;
        }
        if (locations.selectHqWarehouse() != null) {
            return;
        }
        String code = pickHqWarehouseCode();
        Location warehouse = new Location();
        warehouse.setType(LocationType.WAREHOUSE.name());
        warehouse.setHqWarehouse(true);
        warehouse.setName(HQ_WAREHOUSE_NAME);
        warehouse.setCode(code);
        warehouse.setPickupEnabled(false);
        warehouse.setStatus(LocationStatus.ACTIVE.name());
        try {
            locations.insert(warehouse);
        } catch (DuplicateKeyException ignored) {
            // 并发锁定场景下唯一索引兜底，总部仓已由另一事务创建
            return;
        }

        insertDirectRelation(warehouse.getId());
    }

    @Override
    public PlanResource resource() {
        return PlanResource.STORES;
    }

    @Override
    public int currentUsage() {
        return Math.toIntExact(locations.countActiveAndDisabled());
    }

    private void insertDirectRelation(long branchId) {
        BranchRelation relation = new BranchRelation();
        relation.setBranchId(branchId);
        relation.setParentId(0L);
        relation.setPath("/0/");
        relation.setRelationType(RelationType.DIRECT.name());
        relation.setProductSyncMode(ProductSyncMode.AUTO.name());
        relation.setStatus(BranchStatus.ACTIVE.name());
        relation.setJoinedAt(LocalDateTime.now(clock));
        relations.insert(relation);
    }

    private String pickHqWarehouseCode() {
        if (locations.selectByCode(HQ_WAREHOUSE_CODE) == null) {
            return HQ_WAREHOUSE_CODE;
        }
        for (int i = 2; i <= 99; i++) {
            String candidate = "HQ" + String.format("%02d", i);
            if (locations.selectByCode(candidate) == null) {
                return candidate;
            }
        }
        return "HQ" + System.currentTimeMillis();
    }
}
