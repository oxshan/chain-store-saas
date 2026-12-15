package com.chainstore.common.id;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;

/** 基于 Redis INCR 的秒级序列，所有实例共享。 */
public class RedisSecondSequence implements SecondSequence {

    /** 远大于实例之间可能的时钟偏差，保证同一秒的 key 在所有实例用完之前不会过期。 */
    private static final Duration TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redis;
    private final String keyPrefix;

    public RedisSecondSequence(StringRedisTemplate redis, String keyPrefix) {
        this.redis = redis;
        this.keyPrefix = keyPrefix;
    }

    @Override
    public long next(String second) {
        String key = keyPrefix + second;
        Long value = redis.opsForValue().increment(key);
        if (value == null) {
            throw new IllegalStateException("Redis INCR 没有返回值: " + key);
        }
        if (value == 1L) {
            redis.expire(key, TTL);
        }
        return value;
    }
}
