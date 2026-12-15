package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.internal.PlatformDtos.ApplicationDetail;
import com.chainstore.platform.internal.PlatformDtos.ApplicationListItem;
import com.chainstore.platform.internal.PlatformDtos.ApplicationQuery;
import com.chainstore.platform.internal.PlatformDtos.ApproveRequest;
import com.chainstore.platform.internal.PlatformDtos.ApproveResult;
import com.chainstore.platform.internal.PlatformDtos.RejectRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "入驻审核")
@RestController
@RequestMapping("/api/platform/v1/merchant-applications")
class PlatformApplicationController {

    private final ApplicationService service;

    PlatformApplicationController(ApplicationService service) {
        this.service = service;
    }

    @Operation(summary = "入驻申请列表", description = "sort 白名单：createdAt、id")
    @GetMapping
    ApiResponse<PageResult<ApplicationListItem>> page(@ParameterObject ApplicationQuery query) {
        return ApiResponse.ok(service.page(query));
    }

    @Operation(summary = "入驻申请详情", description = "营业执照返回 15 分钟有效的临时查看地址")
    @GetMapping("/{id}")
    ApiResponse<ApplicationDetail> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @Operation(summary = "审核通过", description = "分配套餐与有效期；自动创建商户、商户配置、默认门店（单店）、老板账号")
    @PostMapping("/{id}/approve")
    ApiResponse<ApproveResult> approve(@PathVariable long id, @Valid @RequestBody ApproveRequest request) {
        return ApiResponse.ok(service.approve(id, request));
    }

    @Operation(summary = "驳回", description = "必须填写原因")
    @PostMapping("/{id}/reject")
    ApiResponse<Void> reject(@PathVariable long id, @Valid @RequestBody RejectRequest request) {
        service.reject(id, request.reason());
        return ApiResponse.ok();
    }
}
