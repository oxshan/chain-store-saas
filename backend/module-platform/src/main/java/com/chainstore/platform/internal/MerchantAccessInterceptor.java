package com.chainstore.platform.internal;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 访问时校验商户是否可用（issue #1：停用商户 token 全部失效、C 端返回"店铺暂停营业"；套餐过期同样处理）。
 *
 * <ul>
 *   <li>商户后台（带商户 token 的请求）：商户不存在、已停用、套餐到期，或 token 是停用前签发的 → 401；</li>
 *   <li>C 端带 {@code {shopCode}} 的接口：店铺不存在 → {@code 113005}；已停用或套餐到期 → {@code 111001 店铺暂停营业}。</li>
 * </ul>
 */
@Component
class MerchantAccessInterceptor implements HandlerInterceptor {

    private static final String SHOP_CODE = "shopCode";

    private final MerchantDirectory merchants;
    private final MerchantTokenGuard tokenGuard;

    MerchantAccessInterceptor(MerchantDirectory merchants, MerchantTokenGuard tokenGuard) {
        this.merchants = merchants;
        this.tokenGuard = tokenGuard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        LoginUser user = LoginUser.current().orElse(null);
        if (user != null && user.realm() == Realm.MERCHANT) {
            Merchant merchant = merchants.findById(user.merchantId());
            if (merchant == null || !merchants.isAvailable(merchant) || tokenGuard.isRevoked(merchant.getId(), issuedAt())) {
                throw new BizException(CommonErrorCode.UNAUTHORIZED);
            }
            return true;
        }
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
                && variables.get(SHOP_CODE) instanceof String shopCode) {
            merchants.requireOpenShop(shopCode);
        }
        return true;
    }

    private static java.time.Instant issuedAt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getCredentials() instanceof Jwt jwt ? jwt.getIssuedAt() : null;
    }
}
