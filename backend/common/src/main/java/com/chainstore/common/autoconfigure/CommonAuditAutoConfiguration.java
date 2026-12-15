package com.chainstore.common.autoconfigure;

import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** 审计日志（有数据库就有）。 */
@AutoConfiguration(
        after = CommonCoreAutoConfiguration.class,
        afterName = {
            "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
            "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
        })
public class CommonAuditAutoConfiguration {

    @Bean
    @ConditionalOnBean(JdbcClient.class)
    @ConditionalOnMissingBean
    public AuditLogger auditLogger(JdbcClient jdbc, SnowflakeIdGenerator ids, JsonMapper jsonMapper, Clock clock) {
        return new AuditLogger(jdbc, ids, jsonMapper, clock);
    }
}
