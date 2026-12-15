package com.chainstore.auth.service;

import java.time.Duration;

/** 员工密码登录失败计数：同一手机号 15 分钟内输错 5 次后锁定到窗口结束。 */
public interface LoginFailureService {

    int MAX_FAILURES = 5;
    Duration WINDOW = Duration.ofMinutes(15);

    boolean isLocked(String phone);

    void recordFailure(String phone);

    void reset(String phone);
}
