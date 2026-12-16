package com.chainstore.order.controller;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.service.MallOrderShipmentTraceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** C 端顾客订单包裹物流轨迹查询接口。 */
@Tag(name = "顾客订单")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/orders")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@RequiredArgsConstructor
public class MallOrderShipmentTraceController {

    private final MallOrderShipmentTraceService mallOrderShipmentTraceService;

    @Operation(
            summary = "查询我的订单包裹物流轨迹",
            description = "校验店铺单归属当前顾客且包裹属于该店铺单，返回物流状态摘要与按时间倒序的轨迹列表；refresh=true 时实时向物流服务补查并幂等入库。")
    @GetMapping("/{shopOrderId}/shipments/{shipmentId}/traces")
    public ApiResponse<ShipmentTraceSummaryDTO> traces(
            @PathVariable String shopCode,
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shopOrderId,
            @Parameter(schema = @Schema(type = "string")) @PathVariable long shipmentId,
            @RequestParam(defaultValue = "false") boolean refresh,
            @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(mallOrderShipmentTraceService.getTraces(
                shopCode, shopOrderId, shipmentId, user.userId(), refresh));
    }
}
