package com.chainstore.app.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** StoreLocationApi 中 F2 用到的 listAll / findByIds；其余方法在 F3 实现前不可用。 */
@Timeout(30)
class StoreLocationApiTest extends IntegrationTest {

    @Autowired
    StoreLocationApi api;
    @Autowired
    JdbcClient jdbc;

    private long location(long merchantId, String code, String name, String type, String status, String hours) {
        long id = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, address, lat, lng,
                    business_hours, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, ?, 0, ?, ?, '南京西路 1 号', 31.2288000, 121.4521000, ?, 1, ?, NOW(3), NOW(3))
                """).params(id, merchantId, type, name, code, hours, status).update();
        return id;
    }

    @Test
    void listAllAndFindByIdsStayInsideTheCurrentMerchantAndIncludeDisabled() {
        long a = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        long b = a + 1;
        long second = location(a, "S002", "二店", "STORE", "DISABLED", null);
        long first = location(a, "S001", "一店", "STORE", "ACTIVE",
                "[{\"weekday\":3,\"open\":\"10:00\",\"close\":\"20:00\"},{\"weekday\":1,\"open\":\"09:00\",\"close\":\"21:00\"}]");
        long warehouse = location(a, "W001", "总部仓", "WAREHOUSE", "ACTIVE", null);
        long foreign = location(b, "S001", "别家的店", "STORE", "ACTIVE", null);

        List<LocationInfo> all = MerchantContext.callAs(a, api::listAll);
        assertThat(all).extracting(LocationInfo::getId).containsExactly(first, second, warehouse);
        LocationInfo one = all.getFirst();
        assertThat(one.getType()).isEqualTo(LocationType.STORE);
        assertThat(one.getStatus()).isEqualTo(LocationStatus.ACTIVE);
        assertThat(one.getAddress()).isEqualTo("南京西路 1 号");
        assertThat(one.getLat()).isEqualByComparingTo("31.2288");
        assertThat(one.getBusinessHours()).extracting(h -> h.getWeekday()).containsExactly(1, 3);
        assertThat(one.getBusinessHours().getFirst().getOpen()).isEqualTo(LocalTime.of(9, 0));
        assertThat(all.get(1).getStatus()).isEqualTo(LocationStatus.DISABLED);
        assertThat(all.get(1).getBusinessHours()).isEmpty();
        assertThat(all.get(2).getType()).isEqualTo(LocationType.WAREHOUSE);

        // 别的商户的 ID 被忽略
        assertThat(MerchantContext.callAs(a, () -> api.findByIds(List.of(warehouse, foreign, second))))
                .extracting(LocationInfo::getId).containsExactly(second, warehouse);
        assertThat(MerchantContext.callAs(a, () -> api.findByIds(List.of()))).isEmpty();
        assertThat(MerchantContext.callAs(b, api::listAll)).extracting(LocationInfo::getId).containsExactly(foreign);

        // 没有商户上下文：多租户插件拒绝（MyBatis 会包一层）
        assertThatThrownBy(api::listAll).satisfiesAnyOf(
                e -> assertThat(e).isInstanceOf(MissingMerchantContextException.class),
                e -> assertThat(e).hasRootCauseInstanceOf(MissingMerchantContextException.class));
        assertThatThrownBy(() -> MerchantContext.callAs(a, () -> api.get(first))).isInstanceOf(UnsupportedOperationException.class);
    }
}
