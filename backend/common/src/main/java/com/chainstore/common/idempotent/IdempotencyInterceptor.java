package com.chainstore.common.idempotent;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * {@code Idempotency-Key} 幂等拦截器，对标注了 {@link Idempotent} 的接口生效。
 *
 * <ul>
 *   <li>首次请求：占用 key，正常处理；处理完由 {@link IdempotencyResponseAdvice} 保存结果（24 小时）。</li>
 *   <li>重复请求且已有结果：不再执行业务，直接返回保存的结果（响应头带 {@code Idempotency-Replayed: true}）。</li>
 *   <li>重复请求但前一个还在处理：返回 {@code 103002 请求正在处理中}。</li>
 *   <li>处理结果不是 HTTP 200（未捕获异常、鉴权失败等）：不保存，释放 key，允许用同一个 key 重试。</li>
 * </ul>
 * key 的作用域是"调用人 + 接口"：不同用户、不同接口即使 key 相同也互不影响，也读不到别人的结果。
 */
public class IdempotencyInterceptor implements HandlerInterceptor {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotency-Replayed";
    static final String ATTR_KEY = IdempotencyInterceptor.class.getName() + ".key";
    static final String ATTR_STORED = IdempotencyInterceptor.class.getName() + ".stored";

    private static final Logger log = LoggerFactory.getLogger(IdempotencyInterceptor.class);
    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_\\-:.]{8,128}");

    private final IdempotencyStore store;
    private final ApiResponseWriter writer;
    private final String keyPrefix;

    public IdempotencyInterceptor(IdempotencyStore store, ApiResponseWriter writer, String keyPrefix) {
        this.store = store;
        this.writer = writer;
        this.keyPrefix = keyPrefix;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Idempotent.class)) {
            return true;
        }
        if (request.getAttribute(ATTR_KEY) != null) {
            return true; // 错误转发等二次进入
        }
        String header = request.getHeader(HEADER);
        if (header == null || header.isBlank()) {
            throw new BizException(CommonErrorCode.IDEMPOTENCY_KEY_REQUIRED);
        }
        if (!VALID_KEY.matcher(header).matches()) {
            throw new BizException(CommonErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
        String key = keyPrefix + digest(caller() + '\n' + request.getMethod() + '\n' + request.getRequestURI() + '\n' + header);
        IdempotencyStore.Begin begin = store.begin(key);
        switch (begin.state()) {
            case ACQUIRED -> {
                request.setAttribute(ATTR_KEY, key);
                return true;
            }
            case COMPLETED -> {
                response.setHeader(REPLAYED_HEADER, "true");
                writer.writeJson(response, begin.response().status(), begin.response().body());
                return false;
            }
            default -> throw new BizException(CommonErrorCode.REQUEST_IN_PROGRESS);
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        Object key = request.getAttribute(ATTR_KEY);
        if (key != null && request.getAttribute(ATTR_STORED) == null) {
            try {
                store.release((String) key);
            } catch (RuntimeException e) {
                log.warn("释放幂等 key 失败，将在处理中标记过期后自动释放", e);
            }
        }
    }

    private static String caller() {
        return LoginUser.current()
                .map(user -> user.realm() + ":" + user.userId() + ":" + user.merchantId())
                .orElse("anonymous");
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
