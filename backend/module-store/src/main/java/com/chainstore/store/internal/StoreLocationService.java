package com.chainstore.store.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.store.api.StoreLocationApi;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F1 用到的最小实现：商户开通时创建默认门店。门店管理、仓库、自提时段由 F3 在此基础上扩展。 */
@Service
class StoreLocationService implements StoreLocationApi {

    /** 默认门店的编码；商户内唯一（唯一索引 merchant_id + code），重复开通会被索引挡住 */
    static final String DEFAULT_STORE_CODE = "S001";

    private final LocationMapper locations;
    private final BranchRelationMapper relations;
    private final Clock clock;

    StoreLocationService(LocationMapper locations, BranchRelationMapper relations, Clock clock) {
        this.locations = locations;
        this.relations = relations;
        this.clock = clock;
    }

    @Override
    @Transactional
    public long createDefaultStore(String name, String phone) {
        Location store = new Location();
        store.setType("STORE");
        store.setHqWarehouse(false);
        store.setName(name);
        store.setCode(DEFAULT_STORE_CODE);
        store.setPhone(phone);
        store.setPickupEnabled(true);
        store.setStatus("ACTIVE");
        locations.insert(store);

        BranchRelation relation = new BranchRelation();
        relation.setBranchId(store.getId());
        relation.setParentId(0L);
        relation.setPath("/0/");
        relation.setRelationType("DIRECT");
        relation.setProductSyncMode("AUTO");
        relation.setStatus("ACTIVE");
        relation.setJoinedAt(LocalDateTime.now(clock));
        relations.insert(relation);
        return store.getId();
    }

    @Override
    public int countLocations() {
        return Math.toIntExact(locations.selectCount(Wrappers.emptyWrapper()));
    }
}
