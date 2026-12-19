package com.chainstore.platform.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.PlanPageReqDTO;
import com.chainstore.platform.dto.PlanRspDTO;
import com.chainstore.platform.dto.PlanSaveReqDTO;
import com.chainstore.platform.dto.PlanStatusReqDTO;
import com.chainstore.platform.service.PlanService;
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
public class PlatformPlanController {

    private final PlanService planService;

    public PlatformPlanController(PlanService planService) {
        this.planService = planService;
    }

    @Operation(summary = "套餐列表", description = "sort 白名单：createdAt、maxStores、maxProducts、id")
    @GetMapping
    public ApiResponse<PageResult<PlanRspDTO>> page(@ParameterObject PlanPageReqDTO query) {
        return ApiResponse.ok(planService.page(query));
    }

    @Operation(summary = "新建套餐")
    @PostMapping
    public ApiResponse<PlanRspDTO> create(@Valid @RequestBody PlanSaveReqDTO request) {
        return ApiResponse.ok(planService.create(request));
    }

    @Operation(summary = "编辑套餐")
    @PutMapping("/{id}")
    public ApiResponse<PlanRspDTO> update(@PathVariable long id, @Valid @RequestBody PlanSaveReqDTO request) {
        return ApiResponse.ok(planService.update(id, request));
    }

    @Operation(summary = "启用 / 停用套餐", description = "停用后不能再分配给商户，已在用的商户不受影响")
    @PatchMapping("/{id}/status")
    public ApiResponse<PlanRspDTO> changeStatus(@PathVariable long id, @Valid @RequestBody PlanStatusReqDTO request) {
        return ApiResponse.ok(planService.changeStatus(id, request.getStatus()));
    }
}
