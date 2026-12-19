package com.chainstore.platform.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.dto.MallShopRspDTO;
import com.chainstore.platform.service.MerchantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "店铺")
@RestController
public class MallShopController {

    private final MerchantService merchantService;

    public MallShopController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    @Operation(summary = "店铺基本信息（免登录）", description = "店铺不存在返回 113001；已停用或套餐到期返回 111001「店铺暂停营业」；未完成开店初始化时 setupCompleted=false")
    @SecurityRequirements
    @GetMapping("/api/mall/v1/{shopCode}/shop")
    public ApiResponse<MallShopRspDTO> shop(@PathVariable String shopCode) {
        return ApiResponse.ok(merchantService.mallShop(shopCode));
    }
}
