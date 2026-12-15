package com.chainstore.auth.internal.staff;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 员工密码登录失败计数：同一手机号 15 分钟内输错 5 次后锁定到窗口结束。 */
@Component
class LoginFailureCounter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String KEY = "auth:staff-login-fail:";

    private final StringRedisTemplate redis;

    LoginFailureCounter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    boolean isLocked(String phone) {
        String value = redis.opsForValue().get(KEY + phone);
        return value != null && Long.parseLong(value) >= MAX_FAILURES;
    }

    void recordFailure(String phone) {
        Long count = redis.opsForValue().increment(KEY + phone);
        if (count != null && count == 1L) {
            redis.expire(KEY + phone, WINDOW);
        }
    }

    void reset(String phone) {
        redis.delete(KEY + phone);
    }
}
