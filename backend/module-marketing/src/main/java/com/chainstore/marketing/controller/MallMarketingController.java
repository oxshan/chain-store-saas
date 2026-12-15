package com.chainstore.marketing.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.marketing.dto.MallCouponTemplateRspDTO;
import com.chainstore.marketing.dto.MallFullReductionRspDTO;
import com.chainstore.marketing.dto.MallMemberCouponQueryReqDTO;
import com.chainstore.marketing.dto.MallMemberCouponRspDTO;
import com.chainstore.marketing.service.MallMarketingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "C 端营销（领券与满减）", description = "C 端领券中心、领券、我的优惠券、生效中满减活动")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}")
public class MallMarketingController {

    private final MallMarketingService mallMarketingService;

    public MallMarketingController(MallMarketingService mallMarketingService) {
        this.mallMarketingService = mallMarketingService;
    }

    @Operation(summary = "领券中心可领券列表", description = "公开可访问；携带顾客 token 时返回已领张数与是否可领")
    @GetMapping("/coupons")
    public ApiResponse<List<MallCouponTemplateRspDTO>> listCoupons(
            @PathVariable String shopCode, @AuthenticationPrincipal LoginUser user) {
        Long customerId = (user != null && user.realm() == Realm.CUSTOMER) ? user.userId() : null;
        return ApiResponse.ok(mallMarketingService.listClaimableCoupons(shopCode, customerId));
    }

    @Operation(summary = "领取优惠券", description = "需顾客登录与 Idempotency-Key；自动确保成为本店会员")
    @PostMapping("/coupons/{templateId}/claim")
    @PreAuthorize("hasAuthority('REALM_CUSTOMER')")
    @Idempotent
    public ApiResponse<MallMemberCouponRspDTO> claimCoupon(
            @PathVariable String shopCode,
            @PathVariable long templateId,
            @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(mallMarketingService.claimCoupon(shopCode, user.userId(), templateId));
    }

    @Operation(summary = "我的优惠券", description = "游标分页；status 可选 UNUSED / USED / EXPIRED")
    @GetMapping("/me/coupons")
    @PreAuthorize("hasAuthority('REALM_CUSTOMER')")
    public ApiResponse<CursorPageResult<MallMemberCouponRspDTO>> myCoupons(
            @PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user,
            @ParameterObject MallMemberCouponQueryReqDTO query) {
        return ApiResponse.ok(mallMarketingService.myCoupons(shopCode, user.userId(), query));
    }

    @Operation(summary = "当前生效的满减活动摘要", description = "公开接口，可按 storeId 过滤当前门店适用活动")
    @GetMapping("/full-reductions/active")
    public ApiResponse<List<MallFullReductionRspDTO>> listActiveFullReductions(
            @PathVariable String shopCode, @RequestParam(required = false) Long storeId) {
        return ApiResponse.ok(mallMarketingService.listActiveFullReductions(shopCode, storeId));
    }
}
