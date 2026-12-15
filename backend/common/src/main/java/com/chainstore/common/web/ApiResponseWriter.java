package com.chainstore.common.web;

import com.chainstore.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** 在 Controller 之外（过滤器、Spring Security 处理器、拦截器）直接向响应写统一响应体。 */
public class ApiResponseWriter {

    private final JsonMapper jsonMapper;

    public ApiResponseWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        writeJson(response, errorCode.httpStatus(), jsonMapper.writeValueAsString(ApiResponse.fail(errorCode)));
    }

    public void writeJson(HttpServletResponse response, int httpStatus, String json) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(httpStatus);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(json);
    }
}
