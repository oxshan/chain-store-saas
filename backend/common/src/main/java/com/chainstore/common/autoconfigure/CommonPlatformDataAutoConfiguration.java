package com.chainstore.common.autoconfigure;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.sms.MockSmsSender;
import com.chainstore.common.sms.SmsProperties;
import com.chainstore.common.sms.SmsSender;
import com.chainstore.common.sms.SmsService;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * 平台级通用数据（{@code sys_} 表）：短信通道与发送日志、行政区划。有数据库才有。
 *
 * <p>短信通道用 {@code chainstore.sms.provider} 切换，目前只有 {@code mock}（默认）；
 * 接真实通道时在这里加一个 {@code havingValue} 不同的 {@link SmsSender} Bean。
 */
@AutoConfiguration(
        after = CommonCoreAutoConfiguration.class,
        afterName = {
            "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
            "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
        })
@ConditionalOnBean(JdbcClient.class)
@EnableConfigurationProperties(SmsProperties.class)
public class CommonPlatformDataAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RegionService regionService(JdbcClient jdbc) {
        return new RegionService(jdbc);
    }

    @Bean
    @ConditionalOnMissingBean(SmsSender.class)
    @ConditionalOnProperty(name = "chainstore.sms.provider", havingValue = "mock", matchIfMissing = true)
    public SmsSender mockSmsSender(SmsProperties properties, JsonMapper jsonMapper, Clock clock) {
        return new MockSmsSender(properties.mock(), jsonMapper, clock);
    }

    @Bean
    @ConditionalOnMissingBean
    public SmsService smsService(SmsSender sender, JdbcClient jdbc, SnowflakeIdGenerator ids, Clock clock) {
        return new SmsService(sender, jdbc, ids, clock);
    }
}
