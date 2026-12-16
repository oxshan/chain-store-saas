package com.chainstore.payment.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.payment.dto.CreatePaymentReqDTO;
import com.chainstore.payment.dto.CreatePaymentRspDTO;
import com.chainstore.payment.dto.PaymentStatusRspDTO;
import com.chainstore.payment.service.MallPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mall/v1/{shopCode}")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@Tag(name = "顾客支付")
@RequiredArgsConstructor
public class MallPaymentController {

    private final MallPaymentService payments;

    @PostMapping("/payments")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true,
            schema = @Schema(type = "string"))
    @Operation(summary = "发起支付", description = "为待支付的 PAY 级订单发起 H5 支付，返回渠道收银台跳转地址。")
    public ApiResponse<CreatePaymentRspDTO> createPayment(
            @PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CreatePaymentReqDTO request,
            HttpServletRequest httpRequest) {
        return ApiResponse.ok(payments.createPayment(shopCode, user.userId(), request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/orders/{payOrderId}/payment-status")
    @Operation(summary = "查询支付结果", description = "查询 PAY 级订单支付状态与履约摘要；sync=true 且待支付时主动向渠道查单补偿。")
    public ApiResponse<PaymentStatusRspDTO> getPaymentStatus(
            @PathVariable String shopCode,
            @PathVariable long payOrderId,
            @RequestParam(defaultValue = "true") boolean sync,
            @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(payments.getPaymentStatus(shopCode, user.userId(), payOrderId, sync));
    }
}
