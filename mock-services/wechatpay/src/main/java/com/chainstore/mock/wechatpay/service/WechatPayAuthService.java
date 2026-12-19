package com.chainstore.mock.wechatpay.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 接口层公共部分：校验请求的 {@code Authorization}（WECHATPAY2-SHA256-RSA2048）、给应答签名、统一的错误应答。
 *
 * <p>错误应答的格式与微信支付一致：HTTP 4xx / 5xx + {@code {"code":"PARAM_ERROR","message":"…"}}。
 */
public interface WechatPayAuthService {

    String SCHEMA = "WECHATPAY2-SHA256-RSA2048";

    /**
     * 校验请求签名。签名串：{@code 方法\nURL（含 query，不含域名）\n时间戳\n随机串\n报文主体\n}。
     *
     * @throws ApiException 401 SIGN_ERROR
     */
    void authenticate(HttpServletRequest request, byte[] body);

    /** 带平台签名的应答。body 为 null 时是 204。 */
    ResponseEntity<byte[]> respond(HttpStatus status, Object body);

    ResponseEntity<byte[]> error(ApiException e);
}
