package com.chainstore.marketing.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.marketing.dto.FullReductionPageReqDTO;
import com.chainstore.marketing.dto.FullReductionRspDTO;
import com.chainstore.marketing.dto.FullReductionSaveReqDTO;
import com.chainstore.marketing.service.FullReductionService;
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

@Tag(name = "满减活动管理", description = "商户后台满减活动管理；同一商户下同一商品在重叠时间与门店仅允许一个生效满减活动")
@RestController
@RequestMapping("/api/merchant/v1/full-reductions")
public class MerchantFullReductionController {

    private final FullReductionService fullReductionService;

    public MerchantFullReductionController(FullReductionService fullReductionService) {
        this.fullReductionService = fullReductionService;
    }

    @Operation(summary = "满减活动列表", description = "按 status / keyword 筛选；sort 白名单：createdAt、startAt、endAt、id")
    @GetMapping
    @RequirePermission("marketing:view")
    public ApiResponse<PageResult<FullReductionRspDTO>> page(@ParameterObject FullReductionPageReqDTO query) {
        return ApiResponse.ok(fullReductionService.page(query));
    }

    @Operation(summary = "满减活动详情")
    @GetMapping("/{id}")
    @RequirePermission("marketing:view")
    public ApiResponse<FullReductionRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(fullReductionService.get(id));
    }

    @Operation(summary = "新建满减活动")
    @PostMapping
    @RequirePermission("marketing:edit")
    public ApiResponse<FullReductionRspDTO> create(@Valid @RequestBody FullReductionSaveReqDTO request) {
        return ApiResponse.ok(fullReductionService.create(request));
    }

    @Operation(summary = "编辑满减活动")
    @PutMapping("/{id}")
    @RequirePermission("marketing:edit")
    public ApiResponse<FullReductionRspDTO> update(
            @PathVariable long id, @Valid @RequestBody FullReductionSaveReqDTO request) {
        return ApiResponse.ok(fullReductionService.update(id, request));
    }

    @Operation(summary = "停用满减活动")
    @PostMapping("/{id}/stop")
    @RequirePermission("marketing:edit")
    public ApiResponse<FullReductionRspDTO> stop(@PathVariable long id) {
        return ApiResponse.ok(fullReductionService.stop(id));
    }
}
