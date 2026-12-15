package com.chainstore.auth.service;

import java.time.Instant;

/**
 * 商户后台 token 的作废（Redis 黑名单）。三种粒度：
 * <ul>
 *   <li>单个 token（退出登录、刷新、切换商户时作废旧 token）：按 {@code jti} 记录，保留到它本来的过期时间；</li>
 *   <li>某个员工在某商户的全部 token（停用、改角色）：记下作废时刻，签发时间不晚于它的一律拒绝；</li>
 *   <li>某个账号在所有商户的全部 token（改密码）：同上，可豁免改密码后新签发的那一个。</li>
 * </ul>
 * token 的签发时间精确到秒，所以和作废同一秒内签发的也算作废（豁免的那个除外）。
 */
public interface TokenRevocationService {

    void revokeToken(String jti, Instant expiresAt);

    void revokeStaff(long staffId);

    /** @param exemptJti 不作废的 token（改密码后签发给当前会话的新 token）；可为 null */
    void revokeAccount(long accountId, String exemptJti);

    boolean isRevoked(String jti, Instant issuedAt, long staffId, long accountId);
}
