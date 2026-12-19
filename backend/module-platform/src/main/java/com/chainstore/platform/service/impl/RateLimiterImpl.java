package com.chainstore.platform.service.impl;

import com.chainstore.platform.service.RateLimiter;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** 固定窗口计数的简单限流（Redis），给免登录接口和登录接口用。 */
@Service
public class RateLimiterImpl implements RateLimiter {

    private final StringRedisTemplate redis;

    public RateLimiterImpl(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        return increment(key, window) <= limit;
    }

    @Override
    public long increment(String key, Duration window) {
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redis.expire(key, window);
        }
        return count == null ? 0 : count;
    }

    @Override
    public long current(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    @Override
    public void reset(String key) {
        redis.delete(key);
    }
}
