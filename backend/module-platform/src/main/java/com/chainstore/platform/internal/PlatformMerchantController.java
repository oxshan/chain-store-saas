package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.internal.PlatformDtos.ChangePlanRequest;
import com.chainstore.platform.internal.PlatformDtos.MerchantDetail;
import com.chainstore.platform.internal.PlatformDtos.MerchantListItem;
import com.chainstore.platform.internal.PlatformDtos.MerchantQuery;
import com.chainstore.platform.internal.PlatformDtos.SuspendRequest;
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
class PlatformMerchantController {

    private final MerchantService service;

    PlatformMerchantController(MerchantService service) {
        this.service = service;
    }

    @Operation(summary = "商户列表", description = "sort 白名单：createdAt、planExpireAt、id")
    @GetMapping
    ApiResponse<PageResult<MerchantListItem>> page(@ParameterObject MerchantQuery query) {
        return ApiResponse.ok(service.page(query));
    }

    @Operation(summary = "商户详情", description = "含套餐限额与用量、平台操作记录")
    @GetMapping("/{id}")
    ApiResponse<MerchantDetail> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @Operation(summary = "停用商户", description = "商户后台 token 全部失效，C 端店铺暂停营业")
    @PostMapping("/{id}/suspend")
    ApiResponse<MerchantDetail> suspend(@PathVariable long id, @Valid @RequestBody(required = false) SuspendRequest request) {
        service.suspend(id, request == null ? null : request.reason());
        return ApiResponse.ok(service.detail(id));
    }

    @Operation(summary = "恢复商户", description = "套餐已到期的需先续期")
    @PostMapping("/{id}/resume")
    ApiResponse<MerchantDetail> resume(@PathVariable long id) {
        service.resume(id);
        return ApiResponse.ok(service.detail(id));
    }

    @Operation(summary = "更换套餐 / 续期", description = "允许降配；超出新上限时存量保留，不能再新增门店或商品")
    @PutMapping("/{id}/plan")
    ApiResponse<MerchantDetail> changePlan(@PathVariable long id, @Valid @RequestBody ChangePlanRequest request) {
        service.changePlan(id, request);
        return ApiResponse.ok(service.detail(id));
    }
}
