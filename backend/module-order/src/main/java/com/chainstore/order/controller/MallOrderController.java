package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.OrderCreateReqDTO;
import com.chainstore.order.dto.OrderCreateRspDTO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.dto.OrderPreviewRspDTO;
import com.chainstore.order.service.OrderCreateService;
import com.chainstore.order.service.OrderPreviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mall/v1/{shopCode}/orders")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@Tag(name = "顾客订单")
@RequiredArgsConstructor
public class MallOrderController {

    private final OrderPreviewService previews;
    private final OrderCreateService orders;

    @PostMapping
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true,
            schema = @Schema(type = "string"))
    @Operation(summary = "创建订单", description = "按服务端重新计算的金额下单，预计金额仅供参考。零元单直接支付成功。")
    public ApiResponse<OrderCreateRspDTO> create(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody OrderCreateReqDTO request) {
        return ApiResponse.ok(orders.create(shopCode, user.userId(), request));
    }

    @PostMapping("/preview")
    @Operation(summary = "确认订单预览", description = "按请求顺序试算购物车已勾选子集或立即购买商品，不占用资源。履约冲突时选组后重新试算。")
    public ApiResponse<OrderPreviewRspDTO> preview(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody OrderPreviewReqDTO request) {
        return ApiResponse.ok(previews.preview(shopCode, user.userId(), request));
    }
}
