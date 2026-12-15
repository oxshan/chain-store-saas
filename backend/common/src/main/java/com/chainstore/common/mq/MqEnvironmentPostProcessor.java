package com.chainstore.common.mq;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * 把 {@code chainstore.mq.endpoints}（RocketMQ 5 代理的 gRPC 地址，如 {@code rocketmq:8081}）展开成官方 starter 的配置项。
 *
 * <p>官方 starter 只要看到 {@code rocketmq.producer.endpoints} 这个键就会创建生产者，值为空时直接启动失败；
 * 所以不能在 application.yml 里写 {@code rocketmq.producer.endpoints: ${ROCKETMQ_ENDPOINTS:}}。
 * 这里改成：启动时读一次 {@code chainstore.mq.endpoints}，非空才定义这些键并置 {@code chainstore.mq.enabled=true}；
 * 为空则完全不启用 RocketMQ（本地消息表照常写入，消息停在 PENDING）。消费者类请加
 * {@code @ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")}。
 *
 * <p>只在启动时读一次，写入的是固定值：属性源里不能回调 environment（会在属性解析时自我重入）。
 * 因此晚于本处理器注册的配置源（例如测试里的 {@code @DynamicPropertySource}）对它不生效，
 * 那种场景直接设置 {@code rocketmq.producer.endpoints} / {@code rocketmq.push-consumer.endpoints} / {@code chainstore.mq.enabled}。
 */
public class MqEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String ENDPOINTS = "chainstore.mq.endpoints";
    static final String ENABLED = "chainstore.mq.enabled";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String endpoints = environment.getProperty(ENDPOINTS);
        if (endpoints == null || endpoints.isBlank()) {
            return;
        }
        environment.getPropertySources().addLast(new MapPropertySource("chainstore-mq", Map.of(
                ENABLED, "true",
                "rocketmq.producer.endpoints", endpoints.trim(),
                "rocketmq.push-consumer.endpoints", endpoints.trim())));
    }
}
