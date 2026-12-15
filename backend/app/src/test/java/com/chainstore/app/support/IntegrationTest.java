package com.chainstore.app.support;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 集成测试基类：真实的 MySQL 8 和 Redis（Testcontainers），完整的应用上下文和过滤器链。
 * 容器在整个测试 JVM 里只启动一次，所有测试类共用；各测试用自己的 merchantId，互不干扰。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("chain_store")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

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

    protected String merchantToken(long merchantId) {
        return "Bearer " + tokens.issue(LoginUser.merchant(merchantId * 10, merchantId, "OWNER"));
    }

    protected String platformToken() {
        return "Bearer " + tokens.issue(LoginUser.platform(1L));
    }
}
