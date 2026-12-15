package com.chainstore.common.autoconfigure;

import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.MerchantContextFilter;
import com.chainstore.common.security.Realm;
import com.chainstore.common.security.SecurityProperties;
import com.chainstore.common.security.TokenService;
import com.chainstore.common.web.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * 认证与鉴权（api-conventions 第 1、6 节）。
 *
 * <ul>
 *   <li>{@code /api/platform/**} 只接受平台 token；{@code /api/merchant/**} 只接受商户 token；</li>
 *   <li>{@code /api/mall/**} 免登录可访问，带了顾客 token 就解析；需要登录的接口自己加
 *       {@code @PreAuthorize("hasAuthority('REALM_CUSTOMER')")}；</li>
 *   <li>{@code /api/callback/**} 放行，由各回调接口自己验签；</li>
 *   <li>其余路径默认拒绝，只有接口文档、健康检查和 {@code chainstore.security.public-paths} 里列出的放行。</li>
 * </ul>
 * 未登录 / token 失效返回 401，无权限返回 403，都是统一响应体。
 */
@AutoConfiguration(afterName = "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(SecurityProperties.class)
@EnableMethodSecurity
public class CommonSecurityAutoConfiguration {

    private static final String[] DEFAULT_PUBLIC_PATHS = {
        "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**",
        "/actuator/health", "/actuator/health/**", "/error"
    };

    @Bean
    @ConditionalOnMissingBean
    public TokenService tokenService(SecurityProperties properties, Clock clock) {
        return new TokenService(properties, clock);
    }

    /** 按路径选择用哪一端的密钥验签。 */
    @Bean
    @ConditionalOnMissingBean
    public AuthenticationManagerResolver<HttpServletRequest> realmAuthenticationManagerResolver(TokenService tokens) {
        Map<Realm, AuthenticationManager> managers = new EnumMap<>(Realm.class);
        for (Realm realm : Realm.values()) {
            JwtAuthenticationProvider provider = new JwtAuthenticationProvider(tokens.decoder(realm));
            provider.setJwtAuthenticationConverter(jwt -> {
                LoginUser user;
                try {
                    user = TokenService.toLoginUser(jwt);
                } catch (RuntimeException e) {
                    throw new BadCredentialsException("token 内容无效", e);
                }
                List<GrantedAuthority> authorities = new ArrayList<>();
                authorities.add(new SimpleGrantedAuthority(user.realm().authority()));
                user.roles().forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
                return UsernamePasswordAuthenticationToken.authenticated(user, jwt, authorities);
            });
            ProviderManager manager = new ProviderManager(provider);
            // 保留已验签的 JWT 作为 credentials：业务侧要读签发时间（例如商户停用后让之前签发的 token 失效）
            manager.setEraseCredentialsAfterAuthentication(false);
            managers.put(realm, manager);
        }
        return request -> managers.get(realmOf(request));
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    public SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http,
            AuthenticationManagerResolver<HttpServletRequest> resolver,
            SecurityProperties properties,
            ApiResponseWriter writer) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, e) -> writer.write(response, CommonErrorCode.UNAUTHORIZED);
        AccessDeniedHandler deniedHandler = (request, response, e) -> writer.write(response, CommonErrorCode.FORBIDDEN);
        String[] extraPublic = properties.publicPaths().toArray(String[]::new);

        http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(DEFAULT_PUBLIC_PATHS).permitAll();
                    if (extraPublic.length > 0) {
                        auth.requestMatchers(extraPublic).permitAll();
                    }
                    auth.requestMatchers("/api/platform/**").hasAuthority(Realm.PLATFORM.authority())
                            .requestMatchers("/api/merchant/**").hasAuthority(Realm.MERCHANT.authority())
                            .requestMatchers("/api/mall/**", "/api/callback/**").permitAll()
                            .anyRequest().denyAll();
                })
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationManagerResolver(resolver)
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .addFilterAfter(new MerchantContextFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    private static Realm realmOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith("/api/platform/")) {
            return Realm.PLATFORM;
        }
        if (path.startsWith("/api/merchant/")) {
            return Realm.MERCHANT;
        }
        return Realm.CUSTOMER;
    }
}
