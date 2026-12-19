package com.chainstore.platform.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.ApplicationApproveReqDTO;
import com.chainstore.platform.dto.ApplicationApproveRspDTO;
import com.chainstore.platform.dto.ApplicationDetailRspDTO;
import com.chainstore.platform.dto.ApplicationListItemRspDTO;
import com.chainstore.platform.dto.ApplicationPageReqDTO;
import com.chainstore.platform.dto.ApplicationRejectReqDTO;
import com.chainstore.platform.service.ApplicationService;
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
public class PlatformApplicationController {

    private final ApplicationService applicationService;

    public PlatformApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @Operation(summary = "入驻申请列表", description = "sort 白名单：createdAt、id")
    @GetMapping
    public ApiResponse<PageResult<ApplicationListItemRspDTO>> page(@ParameterObject ApplicationPageReqDTO query) {
        return ApiResponse.ok(applicationService.page(query));
    }

    @Operation(summary = "入驻申请详情", description = "营业执照返回 15 分钟有效的临时查看地址")
    @GetMapping("/{id}")
    public ApiResponse<ApplicationDetailRspDTO> detail(@PathVariable long id) {
        return ApiResponse.ok(applicationService.detail(id));
    }

    @Operation(summary = "审核通过", description = "分配套餐与有效期；自动创建商户、商户配置、默认门店（单店）、老板账号")
    @PostMapping("/{id}/approve")
    public ApiResponse<ApplicationApproveRspDTO> approve(
            @PathVariable long id, @Valid @RequestBody ApplicationApproveReqDTO request) {
        return ApiResponse.ok(applicationService.approve(id, request));
    }

    @Operation(summary = "驳回", description = "必须填写原因")
    @PostMapping("/{id}/reject")
    public ApiResponse<Void> reject(@PathVariable long id, @Valid @RequestBody ApplicationRejectReqDTO request) {
        applicationService.reject(id, request.getReason());
        return ApiResponse.ok();
    }
}
