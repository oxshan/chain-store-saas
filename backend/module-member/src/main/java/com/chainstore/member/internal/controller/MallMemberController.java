package com.chainstore.member.internal.controller;

import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.member.internal.dto.MyLedgerView;
import com.chainstore.member.internal.dto.MyMemberView;
import com.chainstore.member.internal.service.MemberQueryService;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "我的会员与积分", description = "顾客在当前店铺（商户）的会员信息和积分明细；不同商户的积分互不相通")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/me")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
public class MallMemberController {

    private final ShopDirectory shops;
    private final MemberQueryService queries;

    public MallMemberController(ShopDirectory shops, MemberQueryService queries) {
        this.shops = shops;
        this.queries = queries;
    }

    @Operation(summary = "我在本店的会员信息", description = "还不是本店会员时 data 为 null（不会自动入会）")
    @GetMapping("/member")
    public ApiResponse<MyMemberView> member(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user) {
        ShopRef shop = requireShop(shopCode);
        return ApiResponse.ok(MerchantContext.callAs(shop.merchantId(), () -> queries.myMember(user.userId())));
    }

    @Operation(summary = "我在本店的积分明细", description = "游标分页，按时间倒序；不是会员时为空列表")
    @GetMapping("/points-ledger")
    public ApiResponse<CursorPageResult<MyLedgerView>> ledger(@PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user, @ParameterObject CursorQuery query) {
        ShopRef shop = requireShop(shopCode);
        return ApiResponse.ok(MerchantContext.callAs(shop.merchantId(), () -> queries.myLedger(user.userId(), query)));
    }

    private ShopRef requireShop(String shopCode) {
        ShopRef shop = shops.findByShopCode(shopCode).orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }
}
