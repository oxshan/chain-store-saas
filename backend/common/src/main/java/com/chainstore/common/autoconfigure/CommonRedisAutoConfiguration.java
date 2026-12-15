package com.chainstore.common.autoconfigure;

import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.RedisSecondSequence;
import com.chainstore.common.idempotent.IdempotencyStore;
import com.chainstore.common.idempotent.RedisIdempotencyStore;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/** 依赖 Redis 的能力：订单号的秒级序列、幂等记录的存储。 */
@AutoConfiguration(after = {DataRedisAutoConfiguration.class, CommonCoreAutoConfiguration.class})
@ConditionalOnBean(StringRedisTemplate.class)
public class CommonRedisAutoConfiguration {

    /** 订单号生成器。其他 18 位业务单号（如售后单号）在各自模块里用不同的 key 前缀再建一个。 */
    @Bean
    @ConditionalOnMissingBean
    public OrderNoGenerator orderNoGenerator(Clock clock, StringRedisTemplate redis) {
        return new OrderNoGenerator(clock, new RedisSecondSequence(redis, "seq:order-no:"));
    }

    /** 幂等结果保留 24 小时（api-conventions 第 6 节）。 */
    @Bean
    @ConditionalOnMissingBean
    public IdempotencyStore idempotencyStore(
            StringRedisTemplate redis,
            @Value("${chainstore.idempotency.processing-ttl:5m}") Duration processingTtl,
            @Value("${chainstore.idempotency.result-ttl:24h}") Duration resultTtl) {
        return new RedisIdempotencyStore(redis, processingTtl, resultTtl);
    }
}
