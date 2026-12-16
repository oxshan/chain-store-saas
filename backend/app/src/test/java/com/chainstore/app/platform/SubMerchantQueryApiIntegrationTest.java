package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.SubMerchantQueryApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class SubMerchantQueryApiIntegrationTest extends IntegrationTest {

    @Autowired
    SubMerchantQueryApi subMerchantQueryApi;

    @Autowired
    SnowflakeIdGenerator ids;

    @Autowired
    JdbcClient jdbc;

    @Test
    void readsSubMchidAndRejectsMissingOrDeletedMerchant() {
        long activeId = ids.nextId();
        long unconfiguredId = ids.nextId();
        long deletedId = ids.nextId();
        try {
            insertMerchant(activeId, "subq-a-" + activeId, "1900000888", 0);
            insertMerchant(unconfiguredId, "subq-u-" + unconfiguredId, null, 0);
            insertMerchant(deletedId, "subq-d-" + deletedId, "1900000999", 1);

            assertThat(subMerchantQueryApi.requireSubMchid(activeId)).isEqualTo("1900000888");
            assertThat(subMerchantQueryApi.requireSubMchid(unconfiguredId)).isNull();

            assertThatThrownBy(() -> subMerchantQueryApi.requireSubMchid(deletedId))
                    .isInstanceOfSatisfying(BizException.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(PlatformErrorCode.MERCHANT_NOT_FOUND));
            assertThatThrownBy(() -> subMerchantQueryApi.requireSubMchid(ids.nextId()))
                    .isInstanceOfSatisfying(BizException.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(PlatformErrorCode.MERCHANT_NOT_FOUND));
        } finally {
            jdbc.sql("DELETE FROM plat_merchant WHERE id IN (?, ?, ?)")
                    .params(activeId, unconfiguredId, deletedId).update();
        }
    }

    private void insertMerchant(long id, String shopCode, String subMchid, int deleted) {
        jdbc.sql("""
                INSERT INTO plat_merchant (id, shop_code, name, business_mode, inventory_mode,
                    inventory_mode_locked, express_enabled, pickup_enabled, status, wx_sub_mchid,
                    created_at, updated_at, deleted)
                VALUES (?, ?, '测试商户', 'SINGLE', 'PER_STORE', 0, 1, 1, 'ACTIVE', ?, NOW(3), NOW(3), ?)
                """).params(id, shopCode, subMchid, deleted).update();
    }
}
