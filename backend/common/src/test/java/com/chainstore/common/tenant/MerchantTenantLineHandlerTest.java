package com.chainstore.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 直接驱动多租户插件改写 SQL，验证各种语句都带上商户条件。数据库层面的隔离见 app 模块的集成测试。 */
class MerchantTenantLineHandlerTest {

    private final MerchantTenantLineHandler handler = new MerchantTenantLineHandler(new TenantProperties(null, null));
    private final TenantLineInnerInterceptor interceptor = new StrictTenantLineInnerInterceptor(handler);

    @AfterEach
    void clear() {
        MerchantContext.clear();
    }

    private String rewrite(String sql) {
        return interceptor.parserSingle(sql, null).replaceAll("\\s+", " ");
    }

    @Test
    void defaultIgnoreListIsThePlatformLevelTablesFromTheDataModel() {
        assertThat(new TenantProperties(null, null).ignoreTables()).containsExactly(
                "plat_*", "auth_staff_account", "auth_customer", "auth_customer_address",
                "sys_region", "sys_sms_log", "sys_notification_log",
                "ful_logistics_company", "ful_track_notify_log", "pay_notify_log");
        assertThat(handler.getTenantIdColumn()).isEqualTo("merchant_id");
    }

    @Test
    void platformTablesAreIgnoredIncludingPrefixMatchQuotingAndCase() {
        assertThat(handler.ignoreTable("plat_merchant")).isTrue();
        assertThat(handler.ignoreTable("ful_track_notify_log")).isTrue();
        assertThat(handler.ignoreTable("plat_plan")).isTrue();
        assertThat(handler.ignoreTable("`PLAT_MERCHANT`")).isTrue();
        assertThat(handler.ignoreTable("chainstore.auth_customer")).isTrue();
        assertThat(handler.ignoreTable("sys_region")).isTrue();
    }

    @Test
    void merchantTablesAreNotIgnored() {
        assertThat(handler.ignoreTable("ord_order")).isFalse();
        assertThat(handler.ignoreTable("auth_merchant_staff")).isFalse();
        assertThat(handler.ignoreTable("auth_customer_extra")).as("精确匹配，不是前缀匹配").isFalse();
        assertThat(handler.ignoreTable("platform_x")).isFalse();
        assertThat(handler.ignoreTable("sys_mq_outbox")).isFalse();
    }

    @Test
    void customIgnoreListReplacesDefault() {
        MerchantTenantLineHandler custom = new MerchantTenantLineHandler(new TenantProperties("tenant_id", List.of("foo_*", "bar")));

        assertThat(custom.getTenantIdColumn()).isEqualTo("tenant_id");
        assertThat(custom.ignoreTable("foo_x")).isTrue();
        assertThat(custom.ignoreTable("bar")).isTrue();
        assertThat(custom.ignoreTable("plat_merchant")).isFalse();
    }

    @Test
    void selectGetsMerchantCondition() {
        MerchantContext.set(42L);

        assertThat(rewrite("SELECT id, title FROM ord_order WHERE status = 'PAID'"))
                .isEqualTo("SELECT id, title FROM ord_order WHERE status = 'PAID' AND merchant_id = 42");
    }

    @Test
    void orConditionCannotEscapeTheMerchantFilter() {
        MerchantContext.set(42L);

        assertThat(rewrite("SELECT * FROM ord_order WHERE a = 1 OR b = 2"))
                .isEqualTo("SELECT * FROM ord_order WHERE (a = 1 OR b = 2) AND merchant_id = 42");
    }

    @Test
    void joinsAndSubqueriesAreFilteredOnEveryMerchantTable() {
        MerchantContext.set(42L);

        String joined = rewrite("SELECT o.id FROM ord_order o LEFT JOIN ord_order_item i ON i.order_id = o.id WHERE o.id = 1");
        String nested = rewrite("SELECT * FROM ord_order WHERE id IN (SELECT order_id FROM ord_order_item WHERE qty > 1)");

        assertThat(joined).contains("i.merchant_id = 42").contains("o.merchant_id = 42");
        assertThat(nested).isEqualTo("SELECT * FROM ord_order WHERE id IN "
                + "(SELECT order_id FROM ord_order_item WHERE qty > 1 AND merchant_id = 42) AND merchant_id = 42");
    }

    @Test
    void platformTableInJoinIsLeftAlone() {
        MerchantContext.set(42L);

        String sql = rewrite("SELECT o.id FROM ord_order o JOIN plat_merchant m ON m.id = o.merchant_id");

        assertThat(sql).contains("o.merchant_id = 42").doesNotContain("m.merchant_id = 42");
    }

    @Test
    void updateAndDeleteGetMerchantCondition() {
        MerchantContext.set(42L);

        assertThat(rewrite("UPDATE ord_order SET status = 'X' WHERE id = 1"))
                .isEqualTo("UPDATE ord_order SET status = 'X' WHERE id = 1 AND merchant_id = 42");
        assertThat(rewrite("DELETE FROM ord_order WHERE id = 1"))
                .isEqualTo("DELETE FROM ord_order WHERE id = 1 AND merchant_id = 42");
        assertThat(rewrite("UPDATE ord_order SET status = 'X'")).endsWith("WHERE merchant_id = 42");
    }

    @Test
    void insertGetsMerchantColumn() {
        MerchantContext.set(42L);

        assertThat(rewrite("INSERT INTO ord_order (id, status) VALUES (1, 'X')"))
                .isEqualTo("INSERT INTO ord_order (id, status, merchant_id) VALUES (1, 'X', 42)");
    }

    @Test
    void writingTheMerchantColumnByHandIsRejected() {
        MerchantContext.set(42L);

        // 官方插件看到已有 merchant_id 列就不再注入，会原样写入 43
        assertThatThrownBy(() -> rewrite("INSERT INTO ord_order (id, merchant_id) VALUES (1, 43)"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant_id");
        assertThatThrownBy(() -> rewrite("INSERT INTO ord_order (id, `MERCHANT_ID`) VALUES (1, ?)"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rewrite("UPDATE ord_order SET merchant_id = 43 WHERE id = 1"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rewrite("UPDATE ord_order SET status = 'X', merchant_id = ? WHERE id = 1"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void platformTablesMayWriteAMerchantIdColumn() {
        // 平台级表里的 merchant_id 只是普通外键（例如入驻申请回填商户）
        String sql = "UPDATE plat_merchant_application SET merchant_id = 43 WHERE id = 1";

        assertThat(rewrite(sql)).isEqualTo(sql);
        assertThat(rewrite("INSERT INTO plat_merchant_application (id, merchant_id) VALUES (1, 43)"))
                .isEqualTo("INSERT INTO plat_merchant_application (id, merchant_id) VALUES (1, 43)");
    }

    @Test
    void platformTableSqlIsUntouchedAndNeedsNoContext() {
        String sql = "SELECT * FROM plat_merchant WHERE shop_code = 'abc'";

        assertThat(rewrite(sql)).isEqualTo(sql);
    }

    @Test
    void merchantTableWithoutContextFailsClosed() {
        assertThatThrownBy(() -> rewrite("SELECT * FROM ord_order"))
                .isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> rewrite("DELETE FROM ord_order WHERE id = 1"))
                .isInstanceOf(MissingMerchantContextException.class);
    }
}
