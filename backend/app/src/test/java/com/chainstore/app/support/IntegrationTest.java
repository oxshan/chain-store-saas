package com.chainstore.app.support;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 集成测试基类：真实的 MySQL 8 和 Redis（Testcontainers），完整的应用上下文和过滤器链。
 * 容器在整个测试 JVM 里只启动一次，所有测试类共用；各测试用自己的 merchantId，互不干扰。
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("chain_store")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci",
                    "--max-connections=500");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    static {
        MYSQL.start();
        REDIS.start();
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected TokenService tokens;

    @Autowired
    private JdbcClient fixtureJdbc;

    /** 商户 OWNER 的 token。商户后台接口会校验商户存在且可用、员工存在且启用，所以顺带保证测试商户和员工已建好。 */
    protected String merchantToken(long merchantId) {
        return merchantToken(merchantId, "OWNER");
    }

    /**
     * 测试商户里某个角色的员工 token。每个角色一个固定员工：ID = merchantId × 10 + 角色序号（OWNER 0、ADMIN 1、
     * STORE_MANAGER 2、CLERK 3）；店长、店员没有分配门店（需要门店的测试自己写 auth_staff_location_relation）。
     */
    protected String merchantToken(long merchantId, String role) {
        return "Bearer " + tokens.issue(LoginUser.merchant(ensureStaff(merchantId, role), merchantId, role));
    }

    /** 建测试商户里某个角色的固定员工（已存在则不动），返回员工 ID（也是它的账号 ID）。 */
    protected long ensureStaff(long merchantId, String role) {
        ensureMerchant(merchantId);
        long staffId = merchantId * 10 + ROLES.indexOf(role);
        if (ROLES.indexOf(role) < 0) {
            throw new IllegalArgumentException("未知角色: " + role);
        }
        fixtureJdbc.sql("""
                INSERT IGNORE INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, NULL, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, "fixture-" + staffId, "测试员工 " + staffId).update();
        fixtureJdbc.sql("""
                INSERT IGNORE INTO auth_merchant_staff (id, merchant_id, account_id, role, all_locations, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, merchantId, staffId, role, ROLES.indexOf(role) < 2).update();
        return staffId;
    }

    private static final java.util.List<String> ROLES = java.util.List.of("OWNER", "ADMIN", "STORE_MANAGER", "CLERK");

    /** 测试商户的店铺编码，用于 {@code /api/mall/v1/{shopCode}/...}。 */
    protected String shopCode(long merchantId) {
        ensureMerchant(merchantId);
        return "t" + merchantId;
    }

    /** 建一个正常营业、连锁、库存模式未锁定的测试商户（已存在则不动）。 */
    protected void ensureMerchant(long merchantId) {
        fixtureJdbc.sql("""
                INSERT IGNORE INTO plat_merchant
                    (id, shop_code, name, business_mode, inventory_mode, inventory_mode_locked, status, created_at, updated_at)
                VALUES (?, ?, ?, 'CHAIN', 'PER_STORE', 0, 'ACTIVE', NOW(3), NOW(3))
                """).params(merchantId, "t" + merchantId, "测试商户 " + merchantId).update();
    }

    protected String platformToken() {
        return "Bearer " + tokens.issue(LoginUser.platform(1L));
    }
}
