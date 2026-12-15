package com.chainstore.mock.map.config;

import com.chainstore.mock.map.service.CallLogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/** 记录高德接口（{@code /v3/**}）的每次调用：接口、参数、来源 IP、响应、耗时。记录失败不影响响应。 */
@Component
public class CallLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CallLogFilter.class);
    private static final Map<String, String> APIS = Map.of(
            "/v3/geocode/geo", "geo",
            "/v3/geocode/regeo", "regeo",
            "/v3/ip", "ip",
            "/v3/assistant/inputtips", "inputtips");

    private final CallLogService callLogService;

    public CallLogFilter(CallLogService callLogService) {
        this.callLogService = callLogService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/v3/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, wrapper);
        } finally {
            int durationMs = (int) ((System.nanoTime() - start) / 1_000_000);
            String body = new String(wrapper.getContentAsByteArray(), StandardCharsets.UTF_8);
            wrapper.copyBodyToResponse();
            try {
                String path = request.getRequestURI();
                callLogService.record(APIS.getOrDefault(path, path), describeParams(request), request.getRemoteAddr(), body, durationMs);
            } catch (RuntimeException e) {
                log.warn("记录调用失败", e);
            }
        }
    }

    /** 参数按 "名=值" 用 & 连接（值是解码后的原文，网页上好看）。 */
    private static String describeParams(HttpServletRequest request) {
        StringBuilder sb = new StringBuilder();
        request.getParameterMap().forEach((name, values) -> {
            for (String value : values) {
                sb.append(sb.isEmpty() ? "" : "&").append(name).append('=').append(value);
            }
        });
        return sb.toString();
    }
}
