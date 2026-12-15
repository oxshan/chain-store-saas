package com.chainstore.auth.service;

import java.time.Duration;

/**
 * 登录第一步（密码 / 验证码通过）和第二步（选择商户）之间的凭证：随机串 → 账号 ID，存 Redis。
 * 它不是 token，不能访问任何商户后台接口，只能用来换取某个商户的 token。
 */
public interface LoginTicketService {

    Duration TTL = Duration.ofMinutes(10);

    String create(long accountId);

    /** 凭证对应的账号；不存在或已过期返回 null。 */
    Long peek(String ticket);

    void consume(String ticket);
}
