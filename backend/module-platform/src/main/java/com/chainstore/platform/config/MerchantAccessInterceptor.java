package com.chainstore.platform.config;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 访问时校验商户是否可用（issue #1）。
 *
 * <ul>
 *   <li>商户后台（带商户 token 的请求）：商户不存在、被管理员停用，或 token 是停用前签发的 → 401。
 *       套餐到期<b>不</b>拦：仍可登录，由店铺设置接口的 {@code planExpired} 提示续期；</li>
 *   <li>C 端带 {@code {shopCode}} 的接口：店铺不存在 → {@code 113001}；已停用或套餐到期 → {@code 111001 店铺暂停营业}。</li>
 * </ul>
 */
@Component
public class MerchantAccessInterceptor implements HandlerInterceptor {

    private static final String SHOP_CODE = "shopCode";

    private final MerchantApi merchantApi;
    private final MerchantTokenGuard tokenGuard;

    public MerchantAccessInterceptor(MerchantApi merchantApi, MerchantTokenGuard tokenGuard) {
        this.merchantApi = merchantApi;
        this.tokenGuard = tokenGuard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        LoginUser user = LoginUser.current().orElse(null);
        if (user != null && user.realm() == Realm.MERCHANT) {
            MerchantInfo merchant = merchantApi.find(user.merchantId()).orElse(null);
            // 只有管理员停用才挡住商户后台；套餐到期的商户仍可登录查看并联系平台续期
            if (merchant == null || merchant.status() != MerchantStatus.ACTIVE
                    || tokenGuard.isRevoked(merchant.id(), issuedAt())) {
                throw new BizException(CommonErrorCode.UNAUTHORIZED);
            }
            return true;
        }
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
                && variables.get(SHOP_CODE) instanceof String shopCode) {
            merchantApi.requireOpenShop(shopCode);
        }
        return true;
    }

    private static Instant issuedAt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getCredentials() instanceof Jwt jwt ? jwt.getIssuedAt() : null;
    }
}
