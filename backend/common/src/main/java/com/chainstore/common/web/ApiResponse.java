package com.chainstore.common.web;

import com.chainstore.common.error.ErrorCode;

/**
 * 统一响应体：{@code {code, msg, data, traceId}}。所有接口（包括出错）都返回这个结构。
 *
 * @param code    0 成功；非 0 为错误码
 * @param msg     给人看的提示，前端可直接 toast
 * @param data    业务数据；出错时为 null（参数校验失败时为 {@link ValidationErrors}）
 * @param traceId 链路追踪 ID
 */
public record ApiResponse<T>(int code, String msg, T data, String traceId) {

    public static final int OK_CODE = 0;
    public static final String OK_MSG = "ok";

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(OK_CODE, OK_MSG, data, TraceContext.current());
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return fail(errorCode.code(), errorCode.msg(), null);
    }

    public static <T> ApiResponse<T> fail(int code, String msg, T data) {
        return new ApiResponse<>(code, msg, data, TraceContext.current());
    }
}
