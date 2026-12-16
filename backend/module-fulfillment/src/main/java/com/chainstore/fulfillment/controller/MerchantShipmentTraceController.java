package com.chainstore.fulfillment.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.fulfillment.convert.ShipmentTraceConvert;
import com.chainstore.fulfillment.dto.ShipmentTraceSummaryRspDTO;
import com.chainstore.fulfillment.service.ShipmentTraceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台包裹物流轨迹查询接口。 */
@RestController
@RequestMapping("/api/merchant/v1/shipments")
@Tag(name = "物流轨迹（商户后台）")
@RequiredArgsConstructor
public class MerchantShipmentTraceController {

    private final ShipmentTraceService shipmentTraceService;

    @GetMapping("/{shipmentId}/traces")
    @RequirePermission("order:view")
    @Operation(
            summary = "查询包裹物流轨迹",
            description = "校验包裹归属当前商户，返回包裹状态摘要与按轨迹时间倒序的轨迹列表；refresh=true 时先实时向物流服务补查并幂等入库。")
    public ApiResponse<ShipmentTraceSummaryRspDTO> traces(
            @PathVariable long shipmentId,
            @RequestParam(defaultValue = "false") boolean refresh) {
        ShipmentTraceSummaryDTO summary = refresh
                ? shipmentTraceService.refreshAndListTraces(shipmentId)
                : shipmentTraceService.getTracesByShipmentId(shipmentId);
        return ApiResponse.ok(ShipmentTraceConvert.toSummaryRsp(summary));
    }
}
