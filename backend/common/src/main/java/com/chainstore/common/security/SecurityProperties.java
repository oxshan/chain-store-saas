package com.chainstore.common.security;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 认证配置。
 *
 * @param jwt         三端 token 的签名密钥与有效期
 * @param publicPaths 额外的免登录路径（Ant 风格），例如各端的登录接口；
 *                    {@code /api/mall/**}、{@code /api/callback/**}、接口文档和健康检查已默认放行
 */
@ConfigurationProperties("chainstore.security")
public record SecurityProperties(Jwt jwt, List<String> publicPaths) {

    public SecurityProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
    }

    public record Jwt(RealmKey platform, RealmKey merchant, RealmKey customer) {

        public RealmKey of(Realm realm) {
            return switch (realm) {
                case PLATFORM -> platform;
                case MERCHANT -> merchant;
                case CUSTOMER -> customer;
            };
        }
    }

    /**
     * @param secret HS256 密钥，至少 32 字节；三端必须不同
     * @param ttl    token 有效期
     */
    public record RealmKey(String secret, Duration ttl) {

        public RealmKey {
            ttl = ttl == null ? Duration.ofHours(12) : ttl;
        }
    }
}
