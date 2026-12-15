package com.chainstore.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

class TokenServiceTest {

    static final String PLATFORM_SECRET = "test-only-platform-jwt-secret-0123456789";
    static final String MERCHANT_SECRET = "test-only-merchant-jwt-secret-0123456789";
    static final String CUSTOMER_SECRET = "test-only-customer-jwt-secret-0123456789";

    private static SecurityProperties properties(String platform, String merchant, String customer) {
        return new SecurityProperties(new SecurityProperties.Jwt(
                new SecurityProperties.RealmKey(platform, null),
                new SecurityProperties.RealmKey(merchant, Duration.ofHours(2)),
                new SecurityProperties.RealmKey(customer, null)), null);
    }

    private final TokenService tokens = new TokenService(
            properties(PLATFORM_SECRET, MERCHANT_SECRET, CUSTOMER_SECRET), Clock.systemUTC());

    @Test
    void merchantTokenRoundTripsWithMerchantIdAndRoles() {
        String token = tokens.issue(LoginUser.merchant(1001L, 9007199254740993L, "OWNER"));

        Jwt jwt = tokens.decoder(Realm.MERCHANT).decode(token);
        LoginUser user = TokenService.toLoginUser(jwt);

        assertThat(user.realm()).isEqualTo(Realm.MERCHANT);
        assertThat(user.userId()).isEqualTo(1001L);
        assertThat(user.merchantId()).isEqualTo(9007199254740993L);
        assertThat(user.roles()).containsExactly("OWNER");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(2));
    }

    @Test
    void platformAndCustomerTokensCarryNoMerchant() {
        LoginUser platform = TokenService.toLoginUser(tokens.decoder(Realm.PLATFORM).decode(tokens.issue(LoginUser.platform(1L))));
        LoginUser customer = TokenService.toLoginUser(tokens.decoder(Realm.CUSTOMER).decode(tokens.issue(LoginUser.customer(2L))));

        assertThat(platform.merchantId()).isNull();
        assertThat(customer.realm()).isEqualTo(Realm.CUSTOMER);
        assertThat(customer.userId()).isEqualTo(2L);
    }

    @Test
    void tokenOfOneRealmIsRejectedByTheOthers() {
        String merchantToken = tokens.issue(LoginUser.merchant(1L, 2L));

        assertThatThrownBy(() -> tokens.decoder(Realm.PLATFORM).decode(merchantToken)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> tokens.decoder(Realm.CUSTOMER).decode(merchantToken)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        Clock past = Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC);
        TokenService issuedLongAgo = new TokenService(properties(PLATFORM_SECRET, MERCHANT_SECRET, CUSTOMER_SECRET), past);
        String token = issuedLongAgo.issue(LoginUser.merchant(1L, 2L));

        assertThatThrownBy(() -> tokens.decoder(Realm.MERCHANT).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedPayloadIsRejected() {
        String token = tokens.issue(LoginUser.merchant(1L, 2L));
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]));
        String forged = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.replace("\"merchantId\":\"2\"", "\"merchantId\":\"3\"").getBytes());
        assertThat(forged).isNotEqualTo(parts[1]);

        assertThatThrownBy(() -> tokens.decoder(Realm.MERCHANT).decode(parts[0] + "." + forged + "." + parts[2]))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unsignedTokenIsRejected() {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes());
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"sub\":\"1\",\"realm\":\"MERCHANT\",\"merchantId\":\"2\",\"exp\":4102444800}".getBytes());

        assertThatThrownBy(() -> tokens.decoder(Realm.MERCHANT).decode(header + "." + payload + "."))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void realmClaimIsCheckedEvenIfSignedWithTheRightKey() {
        // 用平台密钥签出一个 realm=MERCHANT 的 token（模拟密钥泄露或误配），平台端仍然拒绝
        TokenService swapped = new TokenService(properties(MERCHANT_SECRET, PLATFORM_SECRET, CUSTOMER_SECRET), Clock.systemUTC());
        String merchantClaimSignedWithPlatformKey = swapped.issue(LoginUser.merchant(1L, 2L));

        assertThatThrownBy(() -> tokens.decoder(Realm.PLATFORM).decode(merchantClaimSignedWithPlatformKey))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shortMissingOrDuplicatedSecretsFailFast() {
        assertThatThrownBy(() -> new TokenService(properties("short", MERCHANT_SECRET, CUSTOMER_SECRET), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("platform");
        assertThatThrownBy(() -> new TokenService(properties(PLATFORM_SECRET, null, CUSTOMER_SECRET), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant");
        assertThatThrownBy(() -> new TokenService(properties(PLATFORM_SECRET, PLATFORM_SECRET, CUSTOMER_SECRET), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("相同");
        assertThatThrownBy(() -> new TokenService(new SecurityProperties(null, null), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void loginUserEnforcesMerchantIdOnlyForMerchantRealm() {
        assertThatThrownBy(() -> new LoginUser(Realm.MERCHANT, 1L, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginUser(Realm.PLATFORM, 1L, 5L, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
