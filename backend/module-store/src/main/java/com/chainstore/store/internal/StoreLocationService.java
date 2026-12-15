package com.chainstore.store.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.MerchantOpened;
import com.chainstore.platform.api.MerchantOpenedListener;
import com.chainstore.platform.api.PlanResource;
import com.chainstore.platform.api.PlanUsageProvider;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F1 用到的最小实现：商户开通时创建默认门店。门店管理、仓库、自提时段由 F3 在此基础上扩展。 */
@Service
class StoreLocationService implements MerchantOpenedListener, PlanUsageProvider {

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

    /** 商户开通：单店商户建一个默认门店（连锁商户由老板自己建门店）。重复调用不会建出第二个。 */
    @Override
    @Transactional
    public void onMerchantOpened(MerchantOpened event) {
        if (event.businessMode() != BusinessMode.SINGLE) {
            return;
        }
        boolean exists = locations.exists(Wrappers.<Location>lambdaQuery().eq(Location::getCode, DEFAULT_STORE_CODE));
        if (!exists) {
            createDefaultStore(event.shopName(), event.ownerPhone());
        }
    }

    /**
     * 在当前商户上下文里创建默认门店，同时写入总分关系。地址、营业时间等留空，由商户在后台补全。
     *
     * @return 库存点 ID（store_location.id）
     */
    long createDefaultStore(String name, String phone) {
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
    public PlanResource resource() {
        return PlanResource.STORES;
    }

    /** 当前商户的库存点数量（门店 + 仓库，含已停用的）。 */
    @Override
    public int currentUsage() {
        return Math.toIntExact(locations.selectCount(Wrappers.emptyWrapper()));
    }
}
