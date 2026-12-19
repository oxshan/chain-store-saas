package com.chainstore.fulfillment.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.fulfillment.dto.LogisticsCompanyRspDTO;
import com.chainstore.fulfillment.service.LogisticsCompanyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 物流公司是平台通用字典，与商户、店铺无关，所以 C 端路径里没有 shopCode。 */
@Tag(name = "物流公司", description = "启用的物流公司（平台字典）")
@RestController
@RequiredArgsConstructor
public class LogisticsCompanyController {

    private final LogisticsCompanyService logisticsCompanyService;

    @Operation(summary = "物流公司列表（C 端）", description = "免登录；只返回启用的，按 sort 升序")
    @GetMapping("/api/mall/v1/logistics-companies")
    public ApiResponse<List<LogisticsCompanyRspDTO>> mallList() {
        return ApiResponse.ok(logisticsCompanyService.listEnabled());
    }

    @Operation(summary = "物流公司列表（商户后台）", description = "只返回启用的，按 sort 升序")
    @GetMapping("/api/merchant/v1/logistics-companies")
    public ApiResponse<List<LogisticsCompanyRspDTO>> merchantList() {
        return ApiResponse.ok(logisticsCompanyService.listEnabled());
    }
}
