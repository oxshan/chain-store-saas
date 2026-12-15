package com.chainstore.common.idempotent;

import com.chainstore.common.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.json.JsonMapper;

/**
 * 幂等请求处理完成后保存结果。只保存 HTTP 200 的结果（业务成功或业务失败都算"处理完成"），
 * 这样重复请求得到的就是同一个结果；Controller 正常返回和全局异常处理器返回的响应体都会经过这里。
 */
@ControllerAdvice
public class IdempotencyResponseAdvice implements ResponseBodyAdvice<Object> {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyResponseAdvice.class);

    private final IdempotencyStore store;
    private final JsonMapper jsonMapper;

    public IdempotencyResponseAdvice(IdempotencyStore store, JsonMapper jsonMapper) {
        this.store = store;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)
                || !(response instanceof ServletServerHttpResponse servletResponse)
                || !(body instanceof ApiResponse<?>)) {
            return body;
        }
        HttpServletRequest http = servletRequest.getServletRequest();
        Object key = http.getAttribute(IdempotencyInterceptor.ATTR_KEY);
        if (key == null || http.getAttribute(IdempotencyInterceptor.ATTR_STORED) != null) {
            return body;
        }
        int status = servletResponse.getServletResponse().getStatus();
        if (status != 200) {
            return body; // 不保存，afterCompletion 会释放 key
        }
        // 先标记：即使下面保存失败也不释放 key，避免业务已执行却允许重放执行第二次
        http.setAttribute(IdempotencyInterceptor.ATTR_STORED, Boolean.TRUE);
        try {
            store.complete((String) key, new IdempotencyStore.StoredResponse(status, jsonMapper.writeValueAsString(body)));
        } catch (RuntimeException e) {
            log.error("保存幂等结果失败，key 在处理中标记过期前的重复请求会收到\"处理中\"", e);
        }
        return body;
    }
}
