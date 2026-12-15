package com.chainstore.common.security;

import com.chainstore.common.tenant.MerchantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 认证通过后，把商户端 token 里的 merchantId 放进 {@link MerchantContext}，请求结束时清除。
 * merchantId 只来自已验签的 token，请求参数、请求头里的 merchantId 一概不认。
 */
public class MerchantContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Long merchantId = LoginUser.current()
                .filter(user -> user.realm() == Realm.MERCHANT)
                .map(LoginUser::merchantId)
                .orElse(null);
        if (merchantId == null) {
            chain.doFilter(request, response);
            return;
        }
        MerchantContext.set(merchantId);
        try {
            chain.doFilter(request, response);
        } finally {
            MerchantContext.clear();
        }
    }
}
