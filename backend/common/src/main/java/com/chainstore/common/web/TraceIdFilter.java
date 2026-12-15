package com.chainstore.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 为每个请求绑定 traceId：沿用上游传入的 {@code X-Trace-Id}（格式合法时），否则新生成。
 * traceId 写入日志 MDC、响应头和统一响应体。
 */
public class TraceIdFilter extends OncePerRequestFilter {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        // 错误转发（/error）也要带上同一个 traceId
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String existing = (String) request.getAttribute(TraceContext.MDC_KEY);
        String traceId = existing != null ? existing : resolve(request);
        request.setAttribute(TraceContext.MDC_KEY, traceId);
        TraceContext.bind(traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }

    private static String resolve(HttpServletRequest request) {
        String incoming = request.getHeader(TraceContext.HEADER);
        if (incoming != null && VALID.matcher(incoming).matches()) {
            return incoming;
        }
        return TraceContext.newTraceId();
    }
}
