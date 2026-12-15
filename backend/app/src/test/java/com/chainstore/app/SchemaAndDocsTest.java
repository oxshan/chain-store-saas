package com.chainstore.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Flyway 迁移结果、接口文档三端分组、健康检查。 */
class SchemaAndDocsTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    private Map<String, String> columns(String table) {
        Map<String, String> columns = new java.util.LinkedHashMap<>();
        jdbc.sql("SELECT column_name, column_type FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = ? ORDER BY ordinal_position")
                .param(table).query((rs, i) -> columns.put(rs.getString(1), rs.getString(2).toLowerCase())).list();
        return columns;
    }

    @Test
    void flywayAppliedAllMigrations() {
        List<String> scripts = jdbc.sql("SELECT script FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank")
                .query(String.class).list();

        assertThat(scripts).containsExactly(
                "V202612150001__platform_create_merchant.sql",
                "V202612150002__common_create_demo_note.sql",
                "V202612150003__common_create_mq_outbox.sql",
                "V202612151600__platform_create_admin_plan_application_setting.sql",
                "V202612151601__common_create_audit_log.sql",
                "V202612151602__auth_create_staff_account.sql",
                "V202612151603__store_create_location.sql");
    }

    @Test
    void platMerchantMatchesTheDataModel() {
        Map<String, String> columns = columns("plat_merchant");

        assertThat(columns).containsEntry("id", "bigint")
                .containsEntry("shop_code", "varchar(32)")
                .containsEntry("name", "varchar(64)")
                .containsEntry("logo_key", "varchar(255)")
                .containsEntry("business_mode", "varchar(32)")
                .containsEntry("inventory_mode", "varchar(32)")
                .containsEntry("inventory_mode_locked", "tinyint(1)")
                .containsEntry("express_enabled", "tinyint(1)")
                .containsEntry("pickup_enabled", "tinyint(1)")
                .containsEntry("plan_id", "bigint")
                .containsEntry("plan_expire_at", "datetime(3)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("wx_sub_mchid", "varchar(32)")
                .containsEntry("application_id", "bigint")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .containsEntry("deleted", "tinyint(1)")
                .doesNotContainKey("merchant_id");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = 'plat_merchant' AND column_name = 'shop_code' AND non_unique = 0")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void outboxTableMatchesTheDataModel() {
        assertThat(columns("sys_mq_outbox"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("topic", "varchar(64)")
                .containsEntry("tag", "varchar(64)")
                .containsEntry("msg_key", "varchar(64)")
                .containsEntry("payload", "json")
                .containsEntry("deliver_at", "datetime(3)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("retry_count", "int");
    }

    @Test
    void tablesUseInnoDbAndUtf8mb4() {
        List<Map<String, Object>> tables = jdbc.sql("SELECT table_name AS t, engine AS e, table_collation AS c "
                + "FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'")
                .query().listOfRows();

        assertThat(tables).hasSize(12).allSatisfy(row -> {
            assertThat(row.get("e")).isEqualTo("InnoDB");
            assertThat(row.get("c")).isEqualTo("utf8mb4_0900_ai_ci");
        });
    }

    @Test
    void sessionTimeZoneIsShanghai() {
        assertThat(jdbc.sql("SELECT TIME_FORMAT(TIMEDIFF(NOW(), UTC_TIMESTAMP()), '%H:%i')").query(String.class).single())
                .isEqualTo("08:00");
    }

    private JsonNode docs(String group) throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs/" + group)).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void openApiIsGroupedByPlatformMerchantAndMall() throws Exception {
        JsonNode platform = docs("platform").get("paths");
        JsonNode merchant = docs("merchant").get("paths");
        JsonNode mall = docs("mall").get("paths");

        assertThat(platform.propertyNames()).isNotEmpty().allMatch(p -> p.startsWith("/api/platform/v1/"));
        assertThat(merchant.propertyNames()).contains("/api/merchant/v1/demo-notes", "/api/merchant/v1/demo-notes/{id}")
                .allMatch(p -> p.startsWith("/api/merchant/v1/"));
        // C 端接口都在某个店铺下；唯一的例外是入驻申请（issue #1）：申请时还没有店铺
        assertThat(mall.propertyNames()).contains("/api/mall/v1/{shopCode}/shop", "/api/mall/v1/merchant-applications")
                .allMatch(p -> p.startsWith("/api/mall/v1/{shopCode}/") || p.startsWith("/api/mall/v1/merchant-applications"));
        assertThat(platform.propertyNames()).contains(
                "/api/platform/v1/auth/login", "/api/platform/v1/plans", "/api/platform/v1/plans/{id}",
                "/api/platform/v1/plans/{id}/status", "/api/platform/v1/merchant-applications",
                "/api/platform/v1/merchant-applications/{id}", "/api/platform/v1/merchant-applications/{id}/approve",
                "/api/platform/v1/merchant-applications/{id}/reject", "/api/platform/v1/merchants",
                "/api/platform/v1/merchants/{id}", "/api/platform/v1/merchants/{id}/suspend",
                "/api/platform/v1/merchants/{id}/resume", "/api/platform/v1/merchants/{id}/plan");
        assertThat(merchant.propertyNames()).contains("/api/merchant/v1/settings");

        // 分页参数以查询参数形式出现在文档里
        List<String> params = new java.util.ArrayList<>();
        merchant.get("/api/merchant/v1/demo-notes").get("get").get("parameters").forEach(p -> params.add(p.get("name").asString()));
        assertThat(params).contains("pageNo", "pageSize", "sort", "status");

        mvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(jsonPath("$.urls[*].url").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "/v3/api-docs/platform", "/v3/api-docs/merchant", "/v3/api-docs/mall")));
    }

    @Test
    void healthEndpointIsPublicButOtherActuatorEndpointsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
