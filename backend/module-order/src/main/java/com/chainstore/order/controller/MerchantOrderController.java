package com.chainstore.order.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.MerchantOrderDetailRspDTO;
import com.chainstore.order.dto.MerchantOrderListItemRspDTO;
import com.chainstore.order.dto.MerchantOrderPageReqDTO;
import com.chainstore.order.dto.SellerRemarkRspDTO;
import com.chainstore.order.dto.SellerRemarkUpdateReqDTO;
import com.chainstore.order.service.MerchantOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台店铺级订单查询与卖家备注接口。 */
@Tag(name = "订单管理（商户端）")
@RestController
@RequestMapping("/api/merchant/v1/orders")
@RequiredArgsConstructor
public class MerchantOrderController {

    private final MerchantOrderService merchantOrderService;

    @Operation(summary = "分页查询店铺级订单列表")
    @RequirePermission("order:view")
    @GetMapping
    public ApiResponse<PageResult<MerchantOrderListItemRspDTO>> list(MerchantOrderPageReqDTO query) {
        return ApiResponse.ok(merchantOrderService.pageOrders(query));
    }

    @Operation(summary = "查询店铺级订单完整详情")
    @RequirePermission("order:view")
    @GetMapping("/{shopOrderId}")
    public ApiResponse<MerchantOrderDetailRspDTO> detail(
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId) {
        return ApiResponse.ok(merchantOrderService.getDetail(shopOrderId));
    }

    @Operation(summary = "修改卖家备注")
    @RequirePermission("order:manage")
    @PatchMapping("/{shopOrderId}/seller-remark")
    public ApiResponse<SellerRemarkRspDTO> updateSellerRemark(
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId,
            @Valid @RequestBody SellerRemarkUpdateReqDTO request) {
        return ApiResponse.ok(merchantOrderService.updateSellerRemark(shopOrderId, request));
    }
}
