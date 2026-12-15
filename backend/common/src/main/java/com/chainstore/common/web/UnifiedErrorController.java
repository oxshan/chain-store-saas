package com.chainstore.common.web;

import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.error.ErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 兜底的 {@code /error}：没有经过 Controller 的错误（容器拒绝的请求、过滤器里抛出的异常）也返回统一响应体，
 * 取代 Spring Boot 默认的错误页 / 默认错误 JSON。
 */
@RestController
public class UnifiedErrorController implements ErrorController {

    @RequestMapping("${spring.web.error.path:${error.path:/error}}")
    public ResponseEntity<ApiResponse<Object>> error(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = attr instanceof Integer i ? i : 500;
        ErrorCode errorCode = switch (status) {
            case 401 -> CommonErrorCode.UNAUTHORIZED;
            case 403 -> CommonErrorCode.FORBIDDEN;
            case 404 -> CommonErrorCode.NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> CommonErrorCode.MEDIA_TYPE_NOT_SUPPORTED;
            default -> status >= 400 && status < 500 ? CommonErrorCode.REQUEST_MALFORMED : CommonErrorCode.INTERNAL_ERROR;
        };
        int httpStatus = status >= 400 && status < 600 ? status : 500;
        return ResponseEntity.status(httpStatus).body(ApiResponse.fail(errorCode));
    }
}
