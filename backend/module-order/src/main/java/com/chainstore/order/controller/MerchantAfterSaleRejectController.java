package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.AfterSaleRejectReqDTO;
import com.chainstore.order.service.AfterSaleRejectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商户售后处理")
@RestController
@RequestMapping("/api/merchant/v1/after-sales")
@RequiredArgsConstructor
public class MerchantAfterSaleRejectController {
    private final AfterSaleRejectService service;

    @Operation(summary = "审核拒绝退货退款申请")
    @RequirePermission("after-sale:manage")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @PostMapping("/{id}/reject")
    public ApiResponse<Void> reject(@PathVariable long id, @Valid @RequestBody AfterSaleRejectReqDTO request) {
        service.reject(id, request.getReason().strip());
        return ApiResponse.ok();
    }

    @Operation(summary = "拒收寄回的商品")
    @RequirePermission("after-sale:manage")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @PostMapping("/{id}/reject-receipt")
    public ApiResponse<Void> rejectReceipt(@PathVariable long id, @Valid @RequestBody AfterSaleRejectReqDTO request) {
        service.rejectReceipt(id, request.getReason().strip());
        return ApiResponse.ok();
    }
}
