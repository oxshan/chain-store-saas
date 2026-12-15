package com.chainstore.common.autoconfigure;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.mq.MqSender;
import com.chainstore.common.mq.OutboxDispatcher;
import com.chainstore.common.mq.OutboxProperties;
import com.chainstore.common.mq.OutboxScheduler;
import com.chainstore.common.mq.RocketMqSender;
import java.time.Clock;
import org.apache.rocketmq.client.core.RocketMQClientTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 消息：本地消息表的写入端（有数据库就有）、RocketMQ 发送端（配置了 {@code rocketmq.producer.endpoints} 才有）、
 * 定时投递（有发送端才启动）。
 */
@AutoConfiguration(
        after = CommonCoreAutoConfiguration.class,
        afterName = {
            "org.apache.rocketmq.client.autoconfigure.RocketMQAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
            "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
        })
@EnableConfigurationProperties(OutboxProperties.class)
public class CommonMqAutoConfiguration {

    @Bean
    @ConditionalOnBean(JdbcClient.class)
    @ConditionalOnMissingBean
    public MqOutbox mqOutbox(JdbcClient jdbc, SnowflakeIdGenerator ids, JsonMapper jsonMapper, Clock clock) {
        return new MqOutbox(jdbc, ids, jsonMapper, clock);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RocketMQClientTemplate.class)
    static class RocketMqConfiguration {

        @Bean
        @ConditionalOnBean(RocketMQClientTemplate.class)
        @ConditionalOnMissingBean(MqSender.class)
        MqSender rocketMqSender(RocketMQClientTemplate template) {
            return new RocketMqSender(template);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBean({MqSender.class, JdbcClient.class, PlatformTransactionManager.class})
    static class DispatcherConfiguration {

        @Bean
        @ConditionalOnMissingBean
        OutboxDispatcher outboxDispatcher(JdbcClient jdbc, PlatformTransactionManager transactionManager,
                MqSender sender, OutboxProperties properties, Clock clock) {
            return new OutboxDispatcher(jdbc, new TransactionTemplate(transactionManager), sender, properties, clock);
        }

        @Bean
        @ConditionalOnProperty(name = "chainstore.outbox.enabled", havingValue = "true", matchIfMissing = true)
        OutboxScheduler outboxScheduler(OutboxDispatcher dispatcher, OutboxProperties properties) {
            return new OutboxScheduler(dispatcher, properties);
        }
    }
}
