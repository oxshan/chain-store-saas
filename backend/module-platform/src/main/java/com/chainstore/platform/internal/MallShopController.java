package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.internal.PlatformDtos.ShopView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "店铺")
@RestController
class MallShopController {

    private final MerchantDirectory merchants;

    MallShopController(MerchantDirectory merchants) {
        this.merchants = merchants;
    }

    @Operation(summary = "店铺基本信息（免登录）", description = "店铺不存在返回 113005；已停用或套餐到期返回 111001「店铺暂停营业」")
    @SecurityRequirements
    @GetMapping("/api/mall/v1/{shopCode}/shop")
    ApiResponse<ShopView> shop(@PathVariable String shopCode) {
        MerchantInfo info = merchants.requireOpenShop(shopCode);
        return ApiResponse.ok(new ShopView(info.shopCode(), info.name(), info.businessMode(), info.expressEnabled(),
                info.pickupEnabled()));
    }
}
