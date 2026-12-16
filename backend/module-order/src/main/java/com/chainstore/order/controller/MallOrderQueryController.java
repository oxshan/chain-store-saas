package com.chainstore.order.controller;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.dto.MallOrderCursorReqDTO;
import com.chainstore.order.dto.MallOrderDetailRspDTO;
import com.chainstore.order.dto.MallOrderListItemRspDTO;
import com.chainstore.order.service.MallOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** C 端 H5 我的订单列表、详情、确认收货与软删接口。 */
@Tag(name = "顾客订单")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/orders")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@RequiredArgsConstructor
public class MallOrderQueryController {

    private final MallOrderService mallOrderService;

    @Operation(summary = "游标分页查询我的订单列表")
    @GetMapping
    public ApiResponse<CursorPageResult<MallOrderListItemRspDTO>> list(
            @PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user,
            MallOrderCursorReqDTO query) {
        return ApiResponse.ok(mallOrderService.listOrders(shopCode, user.userId(), query));
    }

    @Operation(summary = "查询我的订单详情")
    @GetMapping("/{shopOrderId}")
    public ApiResponse<MallOrderDetailRspDTO> detail(
            @PathVariable String shopCode,
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId,
            @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(mallOrderService.getDetail(shopCode, shopOrderId, user.userId()));
    }

    @Operation(summary = "买家确认收货")
    @Idempotent
    @Parameter(name = IdempotencyInterceptor.HEADER, in = ParameterIn.HEADER, required = true,
            schema = @Schema(type = "string"))
    @PostMapping("/{shopOrderId}/confirm-receive")
    public ApiResponse<MallOrderConfirmReceiveRspDTO> confirmReceive(
            @PathVariable String shopCode,
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId,
            @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(mallOrderService.confirmReceive(shopCode, shopOrderId, user.userId()));
    }

    @Operation(summary = "删除（软隐藏）终态订单")
    @DeleteMapping("/{shopOrderId}")
    public ApiResponse<Void> delete(
            @PathVariable String shopCode,
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId,
            @AuthenticationPrincipal LoginUser user) {
        mallOrderService.softDelete(shopCode, shopOrderId, user.userId());
        return ApiResponse.ok();
    }
}
