package com.chainstore.auth.service.impl;

import com.chainstore.auth.service.TokenRevocationService;
import com.chainstore.common.security.SecurityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 商户后台 token 的作废（Redis 黑名单）。三种粒度：
 * <ul>
 *   <li>单个 token（退出登录、刷新、切换商户时作废旧 token）：按 {@code jti} 记录，保留到它本来的过期时间；</li>
 *   <li>某个员工在某商户的全部 token（停用、改角色 / 门店）：记下作废时刻，签发时间不晚于它的一律拒绝；</li>
 *   <li>某个账号在所有商户的全部 token（改密码）：同上，可豁免改密码后新签发的那一个。</li>
 * </ul>
 * token 的签发时间精确到秒，所以和作废同一秒内签发的也算作废（豁免的那个除外）。记录保留一个 token 有效期，过后旧 token 自己也过期了。
 */
@Service
public class TokenRevocationServiceImpl implements TokenRevocationService {

    private static final String TOKEN = "auth:revoked-token:";
    private static final String STAFF = "auth:staff-not-before:";
    private static final String ACCOUNT = "auth:account-not-before:";

    private final StringRedisTemplate redis;
    private final Duration tokenTtl;
    private final Clock clock;

    public TokenRevocationServiceImpl(StringRedisTemplate redis, SecurityProperties security, Clock clock) {
        this.redis = redis;
        this.tokenTtl = security.jwt().merchant().ttl();
        this.clock = clock;
    }

    @Override
    public void revokeToken(String jti, Instant expiresAt) {
        if (jti == null) {
            return;
        }
        Duration remaining = expiresAt == null ? tokenTtl : Duration.between(clock.instant(), expiresAt);
        if (!remaining.isNegative() && !remaining.isZero()) {
            redis.opsForValue().set(TOKEN + jti, "1", remaining.plusSeconds(1));
        }
    }

    @Override
    public void revokeStaff(long staffId) {
        redis.opsForValue().set(STAFF + staffId, notBefore(null), tokenTtl);
    }

    /** @param exemptJti 不作废的 token（改密码后签发给当前会话的新 token）；可为 null */
    @Override
    public void revokeAccount(long accountId, String exemptJti) {
        redis.opsForValue().set(ACCOUNT + accountId, notBefore(exemptJti), tokenTtl);
    }

    @Override
    public boolean isRevoked(String jti, Instant issuedAt, long staffId, long accountId) {
        if (jti != null && Boolean.TRUE.equals(redis.hasKey(TOKEN + jti))) {
            return true;
        }
        return revokedBy(redis.opsForValue().get(STAFF + staffId), jti, issuedAt)
                || revokedBy(redis.opsForValue().get(ACCOUNT + accountId), jti, issuedAt);
    }

    private String notBefore(String exemptJti) {
        return clock.instant().getEpochSecond() + (exemptJti == null ? "" : ":" + exemptJti);
    }

    private static boolean revokedBy(String record, String jti, Instant issuedAt) {
        if (record == null) {
            return false;
        }
        int colon = record.indexOf(':');
        long notBefore = Long.parseLong(colon < 0 ? record : record.substring(0, colon));
        if (colon >= 0 && record.substring(colon + 1).equals(jti)) {
            return false;
        }
        return issuedAt == null || issuedAt.getEpochSecond() <= notBefore;
    }
}
