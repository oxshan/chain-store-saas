package com.chainstore.fulfillment.controller;

import com.chainstore.fulfillment.dto.Kuaidi100CallbackRspDTO;
import com.chainstore.fulfillment.service.Kuaidi100CallbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 快递 100 异步推送回调入口（免登录，由回调签名保护）。 */
@RestController
@RequestMapping("/api/callback/v1/logistics")
@Tag(name = "物流回调")
@RequiredArgsConstructor
public class Kuaidi100CallbackController {

    private final Kuaidi100CallbackService callbackService;

    @PostMapping(value = "/kuaidi100", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "快递 100 异步轨迹推送回调", description = "免登录入口，使用订阅时约定的 salt 做 MD5(param + salt) 验签并幂等入库。")
    public ResponseEntity<Kuaidi100CallbackRspDTO> kuaidi100Push(
            @RequestParam(value = "param", required = false) String param,
            @RequestParam(value = "sign", required = false) String sign) {
        return ResponseEntity.ok(callbackService.handlePush(param, sign));
    }
}
