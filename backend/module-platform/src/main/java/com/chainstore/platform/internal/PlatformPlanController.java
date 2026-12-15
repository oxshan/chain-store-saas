package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.internal.PlatformDtos.PlanQuery;
import com.chainstore.platform.internal.PlatformDtos.PlanRequest;
import com.chainstore.platform.internal.PlatformDtos.PlanStatusRequest;
import com.chainstore.platform.internal.PlatformDtos.PlanView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "套餐管理")
@RestController
@RequestMapping("/api/platform/v1/plans")
class PlatformPlanController {

    private final PlanService service;

    PlatformPlanController(PlanService service) {
        this.service = service;
    }

    @Operation(summary = "套餐列表", description = "sort 白名单：createdAt、maxStores、maxProducts、id")
    @GetMapping
    ApiResponse<PageResult<PlanView>> page(@ParameterObject PlanQuery query) {
        return ApiResponse.ok(service.page(query));
    }

    @Operation(summary = "新建套餐")
    @PostMapping
    ApiResponse<PlanView> create(@Valid @RequestBody PlanRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "编辑套餐")
    @PutMapping("/{id}")
    ApiResponse<PlanView> update(@PathVariable long id, @Valid @RequestBody PlanRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @Operation(summary = "启用 / 停用套餐", description = "停用后不能再分配给商户，已在用的商户不受影响")
    @PatchMapping("/{id}/status")
    ApiResponse<PlanView> changeStatus(@PathVariable long id, @Valid @RequestBody PlanStatusRequest request) {
        return ApiResponse.ok(service.changeStatus(id, request.status()));
    }
}
