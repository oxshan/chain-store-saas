package com.chainstore.order.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.OrderShipmentCreateReqDTO;
import com.chainstore.order.dto.OrderShipmentRspDTO;
import com.chainstore.order.service.MerchantOrderShipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台分包/分次发货接口。 */
@Tag(name = "订单发货（商户端）")
@RestController
@RequestMapping("/api/merchant/v1/orders")
@RequiredArgsConstructor
public class MerchantOrderShipmentController {

    private final MerchantOrderShipmentService merchantOrderShipmentService;

    @Operation(summary = "为快递店铺单创建发货包裹（支持分包/分次发货）")
    @Idempotent
    @RequirePermission("order:manage")
    @PostMapping("/{shopOrderId}/shipments")
    public ApiResponse<OrderShipmentRspDTO> createShipment(
            @PathVariable long shopOrderId,
            @Valid @RequestBody OrderShipmentCreateReqDTO request) {
        return ApiResponse.ok(merchantOrderShipmentService.createShipment(shopOrderId, request));
    }
}
