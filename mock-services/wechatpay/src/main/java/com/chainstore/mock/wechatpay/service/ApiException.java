package com.chainstore.mock.wechatpay.service;

import org.springframework.http.HttpStatus;

/** 接口报错：带 HTTP 状态码和微信支付风格的错误码。 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static ApiException paramError(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "PARAM_ERROR", message);
    }

    public static ApiException invalidRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }
}
