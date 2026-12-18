package com.chainstore.order.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.MerchantDashboardOverviewRspDTO;
import com.chainstore.order.service.MerchantDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台概况首页聚合接口。 */
@Tag(name = "概况首页（商户端）", description = "商户后台概况首页待处理汇总、今日概况与各门店今日订单统计")
@RestController
@RequestMapping("/api/merchant/v1/dashboard")
@RequiredArgsConstructor
public class MerchantDashboardController {

    private final MerchantDashboardService merchantDashboardService;

    @Operation(
            summary = "商户后台概况首页聚合数据",
            description = "按当前员工门店数据权限与可选 locationId 实时聚合待处理数、今日概况及各门店今日订单数；"
                    + "locationId 越权、跨商户或不存在时按交集为空返回 0 与空列表")
    @RequirePermission("dashboard:view")
    @GetMapping("/overview")
    public ApiResponse<MerchantDashboardOverviewRspDTO> overview(
            @Parameter(description = "可选门店 / 库存点 ID", schema = @Schema(type = "string"))
            @RequestParam(required = false) Long locationId) {
        return ApiResponse.ok(merchantDashboardService.getOverview(locationId));
    }
}
