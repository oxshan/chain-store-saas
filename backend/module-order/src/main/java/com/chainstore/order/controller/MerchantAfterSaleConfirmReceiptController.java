package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.service.AfterSaleConfirmReceiptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商户售后处理")
@RestController
@RequestMapping("/api/merchant/v1/after-sales")
@RequiredArgsConstructor
public class MerchantAfterSaleConfirmReceiptController {

    private final AfterSaleConfirmReceiptService service;

    @Operation(summary = "确认收到退回商品并触发退款")
    @RequirePermission("after-sale:manage")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @PostMapping("/{id}/confirm-receipt")
    public ApiResponse<Void> confirmReceipt(@PathVariable long id) {
        service.confirmReceipt(id);
        return ApiResponse.ok();
    }
}
