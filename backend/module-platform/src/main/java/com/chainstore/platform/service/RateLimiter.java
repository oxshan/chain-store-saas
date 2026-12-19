package com.chainstore.platform.service;

import java.time.Duration;

/** 固定窗口计数限流接口（给免登录接口和登录接口用）。 */
public interface RateLimiter {

    /** 窗口内第 {@code limit + 1} 次起返回 false。 */
    boolean tryAcquire(String key, int limit, Duration window);

    /** 计数加一并返回当前值；第一次计数时开始计时。 */
    long increment(String key, Duration window);

    long current(String key);

    void reset(String key);
}
