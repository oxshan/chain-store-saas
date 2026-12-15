package com.chainstore.auth.internal.staff;

import java.time.Duration;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 登录第一步（密码 / 验证码通过）和第二步（选择商户）之间的凭证：随机串 → 账号 ID，存 Redis，10 分钟有效。
 * 它不是 token，不能访问任何商户后台接口，只能用来换取某个商户的 token。
 */
@Component
class LoginTicketStore {

    static final Duration TTL = Duration.ofMinutes(10);
    private static final String KEY = "auth:login-ticket:";

    private final StringRedisTemplate redis;

    LoginTicketStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    String create(long accountId) {
        String ticket = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set(KEY + ticket, Long.toString(accountId), TTL);
        return ticket;
    }

    /** 凭证对应的账号；不存在或已过期返回 null。 */
    Long peek(String ticket) {
        if (ticket == null || !ticket.matches("[0-9a-f]{64}")) {
            return null;
        }
        String value = redis.opsForValue().get(KEY + ticket);
        return value == null ? null : Long.valueOf(value);
    }

    void consume(String ticket) {
        redis.delete(KEY + ticket);
    }
}
