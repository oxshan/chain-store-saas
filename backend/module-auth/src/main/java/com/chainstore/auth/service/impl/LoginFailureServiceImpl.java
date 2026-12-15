package com.chainstore.auth.service.impl;

import com.chainstore.auth.service.LoginFailureService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** 员工密码登录失败计数：同一手机号 15 分钟内输错 5 次后锁定到窗口结束。 */
@Service
public class LoginFailureServiceImpl implements LoginFailureService {

    private static final String KEY = "auth:staff-login-fail:";

    private final StringRedisTemplate redis;

    public LoginFailureServiceImpl(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean isLocked(String phone) {
        String value = redis.opsForValue().get(KEY + phone);
        return value != null && Long.parseLong(value) >= MAX_FAILURES;
    }

    @Override
    public void recordFailure(String phone) {
        Long count = redis.opsForValue().increment(KEY + phone);
        if (count != null && count == 1L) {
            redis.expire(KEY + phone, WINDOW);
        }
    }

    @Override
    public void reset(String phone) {
        redis.delete(KEY + phone);
    }
}
