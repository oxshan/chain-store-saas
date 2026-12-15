package com.chainstore.app.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.store.api.BranchApi;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.BranchNode;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** StoreLocationApi 与 BranchApi 完整跨模块契约集成测试。 */
@Timeout(30)
class StoreLocationApiTest extends IntegrationTest {

    @Autowired
    StoreLocationApi api;
    @Autowired
    BranchApi branchApi;
    @Autowired
    JdbcClient jdbc;

    private long location(
            long merchantId, String code, String name, String type, boolean isHqWarehouse, String status, String hours) {
        long id = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, address, lat, lng,
                    business_hours, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, '南京西路 1 号', 31.2288000, 121.4521000, ?, 1, ?, NOW(3), NOW(3))
                """).params(id, merchantId, type, isHqWarehouse, name, code, hours, status).update();
        return id;
    }

    private void relation(long merchantId, long branchId, String status, String syncMode) {
        long id = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.sql("""
                INSERT INTO store_branch_relation
                    (id, merchant_id, branch_id, parent_id, path, relation_type, product_sync_mode, status, joined_at,
                     created_at, updated_at)
                VALUES (?, ?, ?, 0, '/0/', 'DIRECT', ?, ?, NOW(3), NOW(3), NOW(3))
                """).params(id, merchantId, branchId, syncMode, status).update();
    }

    @Test
    void listAllFindByIdsGetListActiveHqWarehouseAndRequireAccessible() {
        long a = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        long b = a + 1;
        ensureMerchant(a);
        ensureMerchant(b);

        long second = location(a, "S002", "二店", "STORE", false, "DISABLED", null);
        long first = location(a, "S001", "一店", "STORE", false, "ACTIVE",
                "[{\"weekday\":3,\"open\":\"10:00\",\"close\":\"20:00\"},{\"weekday\":1,\"open\":\"09:00\",\"close\":\"21:00\"}]");
        long warehouse = location(a, "HQ01", "总部仓", "WAREHOUSE", true, "ACTIVE", null);
        long foreign = location(b, "S001", "别家的店", "STORE", false, "ACTIVE", null);

        relation(a, first, "ACTIVE", "AUTO");
        relation(a, second, "ACTIVE", "MANUAL");
        relation(a, warehouse, "ACTIVE", "AUTO");
        relation(b, foreign, "ACTIVE", "AUTO");

        List<LocationInfo> all = MerchantContext.callAs(a, api::listAll);
        assertThat(all).extracting(LocationInfo::getId).containsExactly(warehouse, first, second);

        // get
        LocationInfo one = MerchantContext.callAs(a, () -> api.get(first));
        assertThat(one.getType()).isEqualTo(LocationType.STORE);
        assertThat(one.getStatus()).isEqualTo(LocationStatus.ACTIVE);
        assertThat(one.getAddress()).isEqualTo("南京西路 1 号");
        assertThat(one.getLat()).isEqualByComparingTo("31.2288");
        assertThat(one.getBusinessHours()).extracting(h -> h.getWeekday()).containsExactly(1, 3);
        assertThat(one.getBusinessHours().getFirst().getOpen()).isEqualTo(LocalTime.of(9, 0));

        // 别的商户的 ID 按不存在处理
        assertThatThrownBy(() -> MerchantContext.callAs(a, () -> api.get(foreign)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(StoreErrorCode.LOCATION_NOT_FOUND);

        // listActive
        assertThat(MerchantContext.callAs(a, () -> api.listActive(null)))
                .extracting(LocationInfo::getId).containsExactly(warehouse, first);
        assertThat(MerchantContext.callAs(a, () -> api.listActive(LocationType.STORE)))
                .extracting(LocationInfo::getId).containsExactly(first);
        assertThat(MerchantContext.callAs(a, () -> api.listActive(LocationType.WAREHOUSE)))
                .extracting(LocationInfo::getId).containsExactly(warehouse);

        // hqWarehouse
        assertThat(MerchantContext.callAs(a, api::hqWarehouse))
                .isPresent().get().extracting(LocationInfo::getId).isEqualTo(warehouse);
        assertThat(MerchantContext.callAs(b, api::hqWarehouse)).isEmpty();

        // findByIds 忽略别家商户
        assertThat(MerchantContext.callAs(a, () -> api.findByIds(List.of(warehouse, foreign, second))))
                .extracting(LocationInfo::getId).containsExactly(warehouse, second);
        assertThat(MerchantContext.callAs(a, () -> api.findByIds(List.of()))).isEmpty();
        assertThat(MerchantContext.callAs(b, api::listAll)).extracting(LocationInfo::getId).containsExactly(foreign);

        // BranchApi.tree() & listActiveBranches()
        List<BranchNode> tree = MerchantContext.callAs(a, branchApi::tree);
        assertThat(tree).extracting(n -> n.getBranch().getBranchId()).containsExactly(warehouse, first, second);
        List<BranchInfo> activeBranches = MerchantContext.callAs(a, branchApi::listActiveBranches);
        assertThat(activeBranches).extracting(BranchInfo::getBranchId).containsExactly(first);

        // requireAccessible: 无 StaffContext -> 401
        assertThatThrownBy(() -> MerchantContext.callAs(a, () -> api.requireAccessible(first)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(CommonErrorCode.UNAUTHORIZED);

        // requireAccessible: 有 StaffContext（仅可访问 first）
        StaffContext.set(new StaffAccess(1L, 1L, "STORE_MANAGER", false, Set.of(first), Set.of("store:view")));
        try {
            assertThat(MerchantContext.callAs(a, () -> api.requireAccessible(first)).getId()).isEqualTo(first);
            assertThatThrownBy(() -> MerchantContext.callAs(a, () -> api.requireAccessible(second)))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).errorCode())
                    .isEqualTo(CommonErrorCode.FORBIDDEN);
            assertThatThrownBy(() -> MerchantContext.callAs(a, () -> api.requireAccessible(foreign)))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).errorCode())
                    .isEqualTo(StoreErrorCode.LOCATION_NOT_FOUND);
        } finally {
            StaffContext.clear();
        }

        // 无商户上下文拒绝
        assertThatThrownBy(api::listAll).satisfiesAnyOf(
                e -> assertThat(e).isInstanceOf(MissingMerchantContextException.class),
                e -> assertThat(e).hasRootCauseInstanceOf(MissingMerchantContextException.class));
    }

    @Test
    void stockLocationRoutesPerStoreAndSharedInventoryModes() {
        long perStoreMerchant = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        long sharedMerchant = perStoreMerchant + 1;
        ensureMerchant(perStoreMerchant);
        ensureMerchant(sharedMerchant);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode = 'SHARED', inventory_mode_locked = 1 WHERE id = ?")
                .param(sharedMerchant).update();

        long storeA = location(perStoreMerchant, "S001", "独立店", "STORE", false, "ACTIVE", null);
        long disabledA = location(perStoreMerchant, "S002", "停用店", "STORE", false, "DISABLED", null);

        // PER_STORE -> 门店本身
        assertThat(MerchantContext.callAs(perStoreMerchant, () -> api.stockLocation(storeA)).getId()).isEqualTo(storeA);
        assertThatThrownBy(() -> MerchantContext.callAs(perStoreMerchant, () -> api.stockLocation(disabledA)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(StoreErrorCode.LOCATION_DISABLED);

        // SHARED 未建总部仓 -> HQ_WAREHOUSE_MISSING
        long storeB = location(sharedMerchant, "S001", "共享店", "STORE", false, "ACTIVE", null);
        assertThatThrownBy(() -> MerchantContext.callAs(sharedMerchant, () -> api.stockLocation(storeB)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(StoreErrorCode.HQ_WAREHOUSE_MISSING);

        // SHARED 建了总部仓 -> 路由到总部仓
        long hqB = location(sharedMerchant, "HQ01", "总部仓", "WAREHOUSE", true, "ACTIVE", null);
        assertThat(MerchantContext.callAs(sharedMerchant, () -> api.stockLocation(storeB)).getId()).isEqualTo(hqB);
        // 传入仓库 ID 不是 STORE -> LOCATION_NOT_FOUND
        assertThatThrownBy(() -> MerchantContext.callAs(sharedMerchant, () -> api.stockLocation(hqB)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(StoreErrorCode.LOCATION_NOT_FOUND);
    }
}
