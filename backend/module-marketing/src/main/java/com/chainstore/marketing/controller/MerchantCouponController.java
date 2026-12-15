package com.chainstore.marketing.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.marketing.dto.CouponTemplatePageReqDTO;
import com.chainstore.marketing.dto.CouponTemplateRspDTO;
import com.chainstore.marketing.dto.CouponTemplateSaveReqDTO;
import com.chainstore.marketing.service.CouponTemplateService;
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

@Tag(name = "优惠券管理", description = "商户后台优惠券模板管理；店长只读（marketing:view），老板/管理员可编辑（marketing:edit）")
@RestController
@RequestMapping("/api/merchant/v1/coupons")
public class MerchantCouponController {

    private final CouponTemplateService couponTemplateService;

    public MerchantCouponController(CouponTemplateService couponTemplateService) {
        this.couponTemplateService = couponTemplateService;
    }

    @Operation(summary = "优惠券模板列表", description = "按 status / type / keyword 筛选；sort 白名单：createdAt、issuedQty、totalQty、id")
    @GetMapping
    @RequirePermission("marketing:view")
    public ApiResponse<PageResult<CouponTemplateRspDTO>> page(@ParameterObject CouponTemplatePageReqDTO query) {
        return ApiResponse.ok(couponTemplateService.page(query));
    }

    @Operation(summary = "优惠券模板详情")
    @GetMapping("/{id}")
    @RequirePermission("marketing:view")
    public ApiResponse<CouponTemplateRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(couponTemplateService.get(id));
    }

    @Operation(summary = "新建优惠券模板")
    @PostMapping
    @RequirePermission("marketing:edit")
    public ApiResponse<CouponTemplateRspDTO> create(@Valid @RequestBody CouponTemplateSaveReqDTO request) {
        return ApiResponse.ok(couponTemplateService.create(request));
    }

    @Operation(summary = "编辑优惠券模板", description = "已发放的券仅允许修改名称、增发总量（>= 已发量）、每人限领；未发放可改全部规则")
    @PutMapping("/{id}")
    @RequirePermission("marketing:edit")
    public ApiResponse<CouponTemplateRspDTO> update(
            @PathVariable long id, @Valid @RequestBody CouponTemplateSaveReqDTO request) {
        return ApiResponse.ok(couponTemplateService.update(id, request));
    }

    @Operation(summary = "停用优惠券模板", description = "停用后不可再新领；已领出的用户券有效期内仍可使用")
    @PostMapping("/{id}/stop")
    @RequirePermission("marketing:edit")
    public ApiResponse<CouponTemplateRspDTO> stop(@PathVariable long id) {
        return ApiResponse.ok(couponTemplateService.stop(id));
    }
}
