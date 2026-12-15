package com.chainstore.auth.config;

import com.chainstore.auth.service.StaffAccessService;
import com.chainstore.auth.service.TokenRevocationService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 商户后台每个请求（带商户 token）进入 Controller 前：
 * <ol>
 *   <li>按 token 里的员工 ID 实时加载员工：员工 / 账号被停用、token 已作废（退出、停用、改密码、改角色）→ 401；</li>
 *   <li>{@link RequirePermission} 声明的权限点当前角色没有 → 403；</li>
 *   <li>路径变量 {@code storeId} / {@code locationId}、查询参数 {@code storeId} 不在可访问门店里 → 403；</li>
 *   <li>通过后把权限放进 {@link StaffContext}，业务代码可以继续校验请求体里的门店。</li>
 * </ol>
 * 商户被平台停用由平台模块的拦截器先行处理（401）。
 */
@Component
public class StaffAccessInterceptor implements HandlerInterceptor {

    private static final String[] PATH_LOCATION_VARIABLES = {"storeId", "locationId"};
    private static final String QUERY_LOCATION_PARAM = "storeId";

    private final StaffAccessService accessService;
    private final TokenRevocationService revocation;

    public StaffAccessInterceptor(StaffAccessService accessService, TokenRevocationService revocation) {
        this.accessService = accessService;
        this.revocation = revocation;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        LoginUser user = LoginUser.current().filter(u -> u.realm() == Realm.MERCHANT).orElse(null);
        if (user == null) {
            // 免登录接口（登录、发验证码）
            return true;
        }
        Jwt jwt = currentJwt();
        StaffAccess access = accessService.load(user.userId());
        if (access == null || jwt == null
                || revocation.isRevoked(jwt.getId(), jwt.getIssuedAt(), access.staffId(), access.accountId())) {
            throw new BizException(CommonErrorCode.UNAUTHORIZED);
        }

        RequirePermission required = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequirePermission.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequirePermission.class);
        }
        if (required != null && !access.hasPermission(required.value())) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }

        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables) {
            for (String name : PATH_LOCATION_VARIABLES) {
                checkLocation(access, variables.get(name));
            }
        }
        String[] storeIds = request.getParameterValues(QUERY_LOCATION_PARAM);
        if (storeIds != null) {
            for (String storeId : storeIds) {
                checkLocation(access, storeId);
            }
        }
        StaffContext.set(access);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        StaffContext.clear();
    }

    /** 不是数字的值留给参数绑定报 100001/100002；这里只拦截"是合法 ID 但不可访问"的情况。 */
    private static void checkLocation(StaffAccess access, Object value) {
        if (value instanceof String text && !text.isBlank()) {
            long id;
            try {
                id = Long.parseLong(text.trim());
            } catch (NumberFormatException e) {
                return;
            }
            if (!access.canAccessLocation(id)) {
                throw new BizException(CommonErrorCode.FORBIDDEN);
            }
        }
    }

    private static Jwt currentJwt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getCredentials() instanceof Jwt jwt ? jwt : null;
    }
}
