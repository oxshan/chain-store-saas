package com.chainstore.order.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.service.OrderCancelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mall/v1/{shopCode}/orders")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@Tag(name = "顾客订单")
@RequiredArgsConstructor
public class MallOrderCancelController {

    private final OrderCancelService cancellations;

    @PostMapping("/{payOrderId}/cancel")
    @Idempotent
    @Operation(summary = "买家取消未支付订单", description = "仅限本人支付单，已取消时重复请求仍成功。")
    public ApiResponse<Void> cancel(@PathVariable String shopCode, @PathVariable long payOrderId,
            @AuthenticationPrincipal LoginUser user) {
        cancellations.cancelByBuyer(shopCode, payOrderId, user.userId());
        return ApiResponse.ok();
    }
}
