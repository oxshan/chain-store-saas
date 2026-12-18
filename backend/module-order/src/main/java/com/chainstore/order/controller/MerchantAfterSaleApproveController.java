package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.AfterSaleApproveReqDTO;
import com.chainstore.order.service.AfterSaleApproveService;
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
public class MerchantAfterSaleApproveController {
    private final AfterSaleApproveService service;

    @Operation(summary = "审核同意退货退款申请")
    @RequirePermission("after-sale:manage")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @PostMapping("/{id}/approve")
    public ApiResponse<Void> approve(@PathVariable long id, @Valid @RequestBody AfterSaleApproveReqDTO request) {
        service.approve(id, request.getReturnAddress().strip());
        return ApiResponse.ok();
    }
}
