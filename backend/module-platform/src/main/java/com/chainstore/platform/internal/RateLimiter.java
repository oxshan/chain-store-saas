package com.chainstore.platform.internal;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 固定窗口计数的简单限流（Redis），给免登录接口和登录接口用。 */
@Component
class RateLimiter {

    private final StringRedisTemplate redis;

    RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 窗口内第 {@code limit + 1} 次起返回 false。 */
    boolean tryAcquire(String key, int limit, Duration window) {
        return increment(key, window) <= limit;
    }

    /** 计数加一并返回当前值；第一次计数时开始计时。 */
    long increment(String key, Duration window) {
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redis.expire(key, window);
        }
        return count == null ? 0 : count;
    }

    long current(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    void reset(String key) {
        redis.delete(key);
    }
}
