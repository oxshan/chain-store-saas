package com.chainstore.order.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 订单定时兜底扫描配置：注册配置属性并按开关启用调度。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OrderTimerProperties.class)
public class OrderTimerConfiguration {

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "chainstore.order.timer.enabled", havingValue = "true", matchIfMissing = true)
    static class OrderTimerSchedulingConfiguration {
    }
}
