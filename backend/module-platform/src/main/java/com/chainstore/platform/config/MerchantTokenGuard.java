package com.chainstore.platform.config;

import com.chainstore.common.security.SecurityProperties;
import java.time.Duration;
import java.time.Instant;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 商户停用时让它已签发的商户后台 token 全部失效：在 Redis 记下停用时刻，签发时间不晚于它的 token 一律拒绝
 * （即使之后恢复了商户，旧 token 也不能再用，需要重新登录）。记录保留一个 token 有效期，过后旧 token 自己也过期了。
 */
@Component
public class MerchantTokenGuard {

    private static final String KEY = "plat:merchant:token-not-before:";

    private final StringRedisTemplate redis;
    private final Duration tokenTtl;

    public MerchantTokenGuard(StringRedisTemplate redis, SecurityProperties security) {
        this.redis = redis;
        this.tokenTtl = security.jwt().merchant().ttl();
    }

    public void revokeIssuedUntil(long merchantId, Instant instant) {
        redis.opsForValue().set(KEY + merchantId, Long.toString(instant.getEpochSecond()), tokenTtl);
    }

    /** token 的签发时间精确到秒，所以和停用发生在同一秒内签发的也算失效。 */
    public boolean isRevoked(long merchantId, Instant issuedAt) {
        String notBefore = redis.opsForValue().get(KEY + merchantId);
        return notBefore != null && (issuedAt == null || issuedAt.getEpochSecond() <= Long.parseLong(notBefore));
    }
}
