package com.chainstore.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * token 的签发与解析（HS256）。三端各用一把密钥，所以商户端 token 拿到平台端验签就不通过；
 * 另外 token 里的 {@code realm} 声明也会校验，防止密钥被误配成相同时串用。
 *
 * <p>登录接口属于账号权限模块；它校验完账号后调用 {@link #issue(LoginUser)} 签发 token。
 */
public class TokenService {

    static final String CLAIM_REALM = "realm";
    static final String CLAIM_MERCHANT_ID = "merchantId";
    static final String CLAIM_ROLES = "roles";
    private static final int MIN_SECRET_BYTES = 32;

    private final Map<Realm, JwtEncoder> encoders = new EnumMap<>(Realm.class);
    private final Map<Realm, JwtDecoder> decoders = new EnumMap<>(Realm.class);
    private final Map<Realm, Duration> ttls = new EnumMap<>(Realm.class);
    private final Clock clock;

    public TokenService(SecurityProperties properties, Clock clock) {
        this.clock = clock;
        if (properties.jwt() == null) {
            throw new IllegalStateException("缺少配置 chainstore.security.jwt");
        }
        Set<String> seen = new HashSet<>();
        for (Realm realm : Realm.values()) {
            SecurityProperties.RealmKey key = properties.jwt().of(realm);
            String name = "chainstore.security.jwt." + realm.name().toLowerCase() + ".secret";
            if (key == null || key.secret() == null || key.secret().getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
                throw new IllegalStateException(name + " 未配置或不足 " + MIN_SECRET_BYTES + " 字节");
            }
            if (!seen.add(key.secret())) {
                throw new IllegalStateException(name + " 与其他端的密钥相同，三端密钥必须不同");
            }
            SecretKey secretKey = new SecretKeySpec(key.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            encoders.put(realm, new NimbusJwtEncoder(new ImmutableSecret<>(secretKey)));
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey).macAlgorithm(MacAlgorithm.HS256).build();
            JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ZERO);
            timestampValidator.setClock(clock);
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestampValidator, realmValidator(realm)));
            decoders.put(realm, decoder);
            ttls.put(realm, key.ttl());
        }
    }

    /** 按配置的有效期签发。每个 token 带唯一的 {@code jti}，用于退出登录时单独作废。 */
    public String issue(LoginUser user) {
        return issue(user, ttls.get(user.realm()));
    }

    public String issue(LoginUser user, Duration ttl) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .subject(Long.toString(user.userId()))
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim(CLAIM_REALM, user.realm().name())
                .claim(CLAIM_ROLES, new ArrayList<>(user.roles()));
        if (user.merchantId() != null) {
            claims.claim(CLAIM_MERCHANT_ID, Long.toString(user.merchantId()));
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoders.get(user.realm()).encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    /** 某一端的解码器（验签 + 有效期 + realm 校验）。 */
    public JwtDecoder decoder(Realm realm) {
        return decoders.get(realm);
    }

    /**
     * 把已验证的 JWT 转成登录用户。
     *
     * @throws IllegalArgumentException 声明缺失或格式不对
     */
    public static LoginUser toLoginUser(Jwt jwt) {
        Realm realm = Realm.valueOf(jwt.getClaimAsString(CLAIM_REALM));
        long userId = Long.parseLong(jwt.getSubject());
        String merchantId = jwt.getClaimAsString(CLAIM_MERCHANT_ID);
        List<String> roles = jwt.getClaimAsStringList(CLAIM_ROLES);
        return new LoginUser(realm, userId, merchantId == null ? null : Long.valueOf(merchantId),
                roles == null ? Set.of() : Set.copyOf(roles));
    }

    private static OAuth2TokenValidator<Jwt> realmValidator(Realm expected) {
        return jwt -> {
            try {
                if (toLoginUser(jwt).realm() == expected) {
                    return OAuth2TokenValidatorResult.success();
                }
            } catch (RuntimeException e) {
                // 声明缺失或格式不对，按无效 token 处理
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "token 不属于本端", null));
        };
    }
}
