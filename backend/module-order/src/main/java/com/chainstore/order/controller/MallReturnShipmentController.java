package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.ReturnShipmentReqDTO;
import com.chainstore.order.dto.ReturnShipmentRspDTO;
import com.chainstore.order.service.ReturnShipmentService;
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

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@Tag(name = "顾客售后")
public class MallReturnShipmentController {

    private final ReturnShipmentService returns;

    @PostMapping("/api/mall/v1/{shopCode}/after-sales/{id}/return-shipment")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true)
    @Operation(summary = "登记退货寄回运单", description = "按已审核的售后明细寄回，同一售后单只允许登记一个包裹。")
    public ApiResponse<ReturnShipmentRspDTO> register(@PathVariable String shopCode, @PathVariable long id,
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody ReturnShipmentReqDTO request) {
        return ApiResponse.ok(returns.register(shopCode, user.userId(), id, request));
    }
}
