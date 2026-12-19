package com.chainstore.platform.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.MerchantChangePlanReqDTO;
import com.chainstore.platform.dto.MerchantDetailRspDTO;
import com.chainstore.platform.dto.MerchantListItemRspDTO;
import com.chainstore.platform.dto.MerchantPageReqDTO;
import com.chainstore.platform.dto.MerchantSuspendReqDTO;
import com.chainstore.platform.service.MerchantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商户管理")
@RestController
@RequestMapping("/api/platform/v1/merchants")
public class PlatformMerchantController {

    private final MerchantService merchantService;

    public PlatformMerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    @Operation(summary = "商户列表", description = "sort 白名单：createdAt、planExpireAt、id")
    @GetMapping
    public ApiResponse<PageResult<MerchantListItemRspDTO>> page(@ParameterObject MerchantPageReqDTO query) {
        return ApiResponse.ok(merchantService.page(query));
    }

    @Operation(summary = "商户详情", description = "含套餐限额与用量、平台操作记录")
    @GetMapping("/{id}")
    public ApiResponse<MerchantDetailRspDTO> detail(@PathVariable long id) {
        return ApiResponse.ok(merchantService.detail(id));
    }

    @Operation(summary = "停用商户", description = "商户后台 token 全部失效，C 端店铺暂停营业")
    @PostMapping("/{id}/suspend")
    public ApiResponse<MerchantDetailRspDTO> suspend(
            @PathVariable long id, @Valid @RequestBody(required = false) MerchantSuspendReqDTO request) {
        merchantService.suspend(id, request == null ? null : request.getReason());
        return ApiResponse.ok(merchantService.detail(id));
    }

    @Operation(summary = "恢复商户", description = "套餐已到期的需先续期")
    @PostMapping("/{id}/resume")
    public ApiResponse<MerchantDetailRspDTO> resume(@PathVariable long id) {
        merchantService.resume(id);
        return ApiResponse.ok(merchantService.detail(id));
    }

    @Operation(summary = "更换套餐 / 续期", description = "允许降配；超出新上限时存量保留，不能再新增门店或商品")
    @PutMapping("/{id}/plan")
    public ApiResponse<MerchantDetailRspDTO> changePlan(
            @PathVariable long id, @Valid @RequestBody MerchantChangePlanReqDTO request) {
        merchantService.changePlan(id, request);
        return ApiResponse.ok(merchantService.detail(id));
    }
}
