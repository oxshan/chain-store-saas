package com.chainstore.common.security;

import java.util.Optional;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 当前登录用户（从 token 解析）。Controller 里用 {@code @AuthenticationPrincipal LoginUser user} 获取。
 *
 * @param realm      哪一端的 token
 * @param userId     平台管理员 ID / 商户员工 ID / 顾客 ID
 * @param merchantId 商户 ID；只有商户端 token 有
 * @param roles      角色（大写字符串，例如 OWNER、STORE_MANAGER），由账号权限模块定义
 */
public record LoginUser(Realm realm, long userId, Long merchantId, Set<String> roles) {

    public LoginUser {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        if (realm == Realm.MERCHANT && merchantId == null) {
            throw new IllegalArgumentException("商户端用户必须有 merchantId");
        }
        if (realm != Realm.MERCHANT && merchantId != null) {
            throw new IllegalArgumentException("只有商户端用户才有 merchantId");
        }
    }

    public static LoginUser platform(long userId, String... roles) {
        return new LoginUser(Realm.PLATFORM, userId, null, Set.of(roles));
    }

    public static LoginUser merchant(long userId, long merchantId, String... roles) {
        return new LoginUser(Realm.MERCHANT, userId, merchantId, Set.of(roles));
    }

    public static LoginUser customer(long userId) {
        return new LoginUser(Realm.CUSTOMER, userId, null, Set.of());
    }

    /** 当前线程的登录用户；未登录时为空。 */
    public static Optional<LoginUser> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }
}
