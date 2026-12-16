package com.chainstore.payment.config;

import com.chainstore.common.id.LocalSecondSequence;
import com.chainstore.common.id.RedisSecondSequence;
import com.chainstore.common.id.SecondSequence;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 支付核心配置：20 位单号生成器与定时查单补偿调度。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentReconcileProperties.class)
public class PaymentCoreConfiguration {

    @Bean("payNoGenerator")
    public PaymentNoGenerator payNoGenerator(Clock clock, ObjectProvider<StringRedisTemplate> redisProvider) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        SecondSequence sequence = redis == null
                ? new LocalSecondSequence()
                : new RedisSecondSequence(redis, "seq:pay-no:");
        return new PaymentNoGenerator(clock, sequence);
    }

    @Bean("refundNoGenerator")
    public PaymentNoGenerator refundNoGenerator(Clock clock, ObjectProvider<StringRedisTemplate> redisProvider) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        SecondSequence sequence = redis == null
                ? new LocalSecondSequence()
                : new RedisSecondSequence(redis, "seq:refund-no:");
        return new PaymentNoGenerator(clock, sequence);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "chainstore.payment.reconcile.enabled", havingValue = "true", matchIfMissing = true)
    static class PaymentSchedulingConfiguration {
    }
}
