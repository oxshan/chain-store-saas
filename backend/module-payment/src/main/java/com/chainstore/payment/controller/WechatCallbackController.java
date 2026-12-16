package com.chainstore.payment.controller;

import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.bo.CallbackOutcomeBO;
import com.chainstore.payment.dto.WechatCallbackRspDTO;
import com.chainstore.payment.service.WechatCallbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/callback/v1/payments")
@Tag(name = "支付回调")
@RequiredArgsConstructor
public class WechatCallbackController {

    private final WechatCallbackService callbackService;

    @PostMapping("/wechat")
    @Operation(summary = "微信支付/退款异步回调", description = "免登录入口，严格按微信支付 APIv3 规范验签解密并应答。")
    public ResponseEntity<WechatCallbackRspDTO> wechatNotify(
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial,
            @RequestHeader(value = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "Wechatpay-Nonce", required = false) String nonce,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        String body = rawBody == null ? "" : new String(rawBody, StandardCharsets.UTF_8);
        CallbackOutcomeBO outcome = callbackService.handleNotification(
                new NotificationRequest(serial, timestamp, nonce, signature, body));
        return ResponseEntity.status(outcome.getHttpStatus()).body(outcome.getBody());
    }
}
