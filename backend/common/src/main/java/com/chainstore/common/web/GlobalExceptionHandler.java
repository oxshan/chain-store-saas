package com.chainstore.common.web;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.security.LoginUser;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：把所有异常转换成统一响应体。
 *
 * <p>HTTP 状态码规则（api-conventions 第 2 节）：业务失败和参数错误返回 200，靠 {@code code} 区分；
 * 未登录 401、无权限 403、路径不存在 404、未捕获异常 500。响应里不暴露堆栈、SQL 等内部信息。
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE - 100)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Object>> handleBiz(BizException e) {
        ErrorCode errorCode = e.errorCode();
        if (errorCode.httpStatus() >= 500) {
            log.error("业务异常 code={} msg={}", e.code(), e.getMessage(), e);
        } else {
            log.info("业务异常 code={} msg={}", e.code(), e.getMessage());
        }
        return ResponseEntity.status(errorCode.httpStatus())
                .body(ApiResponse.fail(e.code(), e.getMessage(), e.data()));
    }

    /** {@code @Valid} 请求体 / 查询对象校验失败（MethodArgumentNotValidException 是 BindException 的子类）。 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Object>> handleBind(BindException e) {
        return validationFailed(fieldErrors(e.getBindingResult()));
    }

    /** 方法参数上的约束（{@code @RequestParam @Min(1) int x}）校验失败。 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Object>> handleMethodValidation(HandlerMethodValidationException e) {
        List<ValidationErrors.FieldError> errors = new ArrayList<>();
        for (ParameterValidationResult result : e.getParameterValidationResults()) {
            if (result instanceof ParameterErrors parameterErrors) {
                errors.addAll(fieldErrors(parameterErrors));
                continue;
            }
            String name = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                errors.add(new ValidationErrors.FieldError(name, error.getDefaultMessage()));
            }
        }
        return validationFailed(errors);
    }

    /** Service 层 {@code @Validated} 方法校验失败。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Object>> handleConstraintViolation(ConstraintViolationException e) {
        List<ValidationErrors.FieldError> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : e.getConstraintViolations()) {
            errors.add(new ValidationErrors.FieldError(fieldPath(violation.getPropertyPath()), violation.getMessage()));
        }
        return validationFailed(errors);
    }

    /** 请求体无法解析、参数类型不对、缺少必填参数或请求头。 */
    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        ServletRequestBindingException.class
    })
    public ResponseEntity<ApiResponse<Object>> handleMalformed(Exception e) {
        if (hasCause(e, PayloadTooLargeException.class)) {
            return respond(CommonErrorCode.PAYLOAD_TOO_LARGE);
        }
        log.info("请求格式错误: {}", e.getMessage());
        return respond(CommonErrorCode.REQUEST_MALFORMED);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMethodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return respond(CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return respond(CommonErrorCode.MEDIA_TYPE_NOT_SUPPORTED);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Object>> handleNotFound(Exception e) {
        return respond(CommonErrorCode.NOT_FOUND);
    }

    /**
     * 方法级权限（{@code @PreAuthorize}）拒绝：没登录是 401，登录了但没权限是 403。
     * 过滤器层的 401 / 403 由 Spring Security 的处理器输出。
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Object>> handleAccessDenied(AccessDeniedException e) {
        return respond(LoginUser.current().isPresent() ? CommonErrorCode.FORBIDDEN : CommonErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Object>> handleAuthentication(AuthenticationException e) {
        return respond(CommonErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleUnexpected(Exception e) {
        // Spring MVC 自带的其他异常（406 等）沿用它声明的状态码
        if (e instanceof ErrorResponse errorResponse) {
            HttpStatusCode status = errorResponse.getStatusCode();
            if (status.is4xxClientError()) {
                log.info("请求错误 status={}: {}", status.value(), e.getMessage());
                return ResponseEntity.status(status).body(ApiResponse.fail(
                        CommonErrorCode.REQUEST_MALFORMED.code(), CommonErrorCode.REQUEST_MALFORMED.msg(), null));
            }
        }
        log.error("未捕获异常", e);
        return respond(CommonErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ApiResponse<Object>> respond(ErrorCode errorCode) {
        return ResponseEntity.status(errorCode.httpStatus()).body(ApiResponse.fail(errorCode));
    }

    private static ResponseEntity<ApiResponse<Object>> validationFailed(List<ValidationErrors.FieldError> errors) {
        ErrorCode errorCode = CommonErrorCode.PARAM_INVALID;
        return ResponseEntity.status(HttpStatus.OK)
                .body(ApiResponse.fail(errorCode.code(), errorCode.msg(), new ValidationErrors(errors)));
    }

    private static List<ValidationErrors.FieldError> fieldErrors(BindingResult result) {
        List<ValidationErrors.FieldError> errors = new ArrayList<>();
        result.getFieldErrors().forEach(error -> errors.add(
                new ValidationErrors.FieldError(error.getField(), messageOf(error))));
        result.getGlobalErrors().forEach(error -> errors.add(
                new ValidationErrors.FieldError(null, error.getDefaultMessage())));
        return errors;
    }

    private static List<ValidationErrors.FieldError> fieldErrors(ParameterErrors result) {
        List<ValidationErrors.FieldError> errors = new ArrayList<>();
        result.getFieldErrors().forEach(error -> errors.add(
                new ValidationErrors.FieldError(error.getField(), messageOf(error))));
        result.getGlobalErrors().forEach(error -> errors.add(
                new ValidationErrors.FieldError(null, error.getDefaultMessage())));
        return errors;
    }

    /** 类型转换失败时默认提示里带有异常类名，换成通用提示，避免暴露内部信息。 */
    private static String messageOf(org.springframework.validation.FieldError error) {
        return error.isBindingFailure() ? "格式不正确" : error.getDefaultMessage();
    }

    /** 去掉约束路径里的方法名和参数名前缀，只保留字段路径：{@code create.request.skus[0].price → skus[0].price}。 */
    private static String fieldPath(Path path) {
        StringBuilder sb = new StringBuilder();
        boolean parameterSeen = false;
        for (Path.Node node : path) {
            if (node.getKind() == ElementKind.METHOD || node.getKind() == ElementKind.CONSTRUCTOR) {
                continue;
            }
            if (node.getKind() == ElementKind.PARAMETER && !parameterSeen) {
                parameterSeen = true;
                if (path.toString().indexOf('.', path.toString().indexOf(node.getName())) > 0) {
                    continue; // 参数是对象时，后面还有字段路径，省略参数名
                }
            }
            String text = node.toString();
            if (text.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty() && !text.startsWith("[")) {
                sb.append('.');
            }
            sb.append(text);
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
