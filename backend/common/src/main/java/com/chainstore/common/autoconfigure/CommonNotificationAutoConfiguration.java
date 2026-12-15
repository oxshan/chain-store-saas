package com.chainstore.common.autoconfigure;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.notification.config.NotificationProperties;
import com.chainstore.common.notification.mapper.NotificationLogMapper;
import com.chainstore.common.notification.mq.NotificationSmsConsumer;
import com.chainstore.common.notification.service.NotificationService;
import com.chainstore.common.notification.service.impl.NotificationPublisherImpl;
import com.chainstore.common.notification.service.impl.NotificationServiceImpl;
import com.chainstore.common.sms.SmsService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** 短信通知基础设施（F19）：发布契约（走 MqOutbox）、消费处理（幂等 + 重试）、RocketMQ 监听器。 */
@AutoConfiguration(
        after = {
            CommonCoreAutoConfiguration.class,
            CommonMqAutoConfiguration.class,
            CommonPlatformDataAutoConfiguration.class
        },
        afterName = "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
@EnableConfigurationProperties(NotificationProperties.class)
public class CommonNotificationAutoConfiguration {

    @Bean
    @ConditionalOnBean(MqOutbox.class)
    @ConditionalOnMissingBean(NotificationPublisher.class)
    public NotificationPublisher notificationPublisher(MqOutbox mqOutbox) {
        return new NotificationPublisherImpl(mqOutbox);
    }

    @Bean
    @ConditionalOnBean({SqlSessionFactory.class, SmsService.class})
    @ConditionalOnMissingBean(NotificationService.class)
    public NotificationService notificationService(
            NotificationLogMapper logMapper,
            SmsService smsService,
            SnowflakeIdGenerator idGenerator,
            JsonMapper jsonMapper,
            NotificationProperties properties,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        return new NotificationServiceImpl(
                logMapper, smsService, idGenerator, jsonMapper, properties, new TransactionTemplate(transactionManager), clock);
    }

    @Bean
    @ConditionalOnBean(NotificationService.class)
    @ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
    @ConditionalOnMissingBean
    public NotificationSmsConsumer notificationSmsConsumer(NotificationService notificationService, JsonMapper jsonMapper) {
        return new NotificationSmsConsumer(notificationService, jsonMapper);
    }
}
