package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;
import com.chainstore.order.service.AfterSaleSubmitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "顾客售后")
@RestController
@RequiredArgsConstructor
public class MallAfterSaleSubmitController {

    private final AfterSaleSubmitService service;

    @Operation(summary = "提交售后申请", description = "仅退款免审直通退款，退货退款进入待审核状态。")
    @PreAuthorize("hasAuthority('REALM_CUSTOMER')")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @PostMapping("/api/mall/v1/{shopCode}/after-sales")
    public ApiResponse<AfterSaleCreateRspDTO> submit(
            @PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody AfterSaleCreateReqDTO request) {
        return ApiResponse.ok(service.submit(shopCode, user.userId(), request));
    }
}
