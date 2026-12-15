package com.chainstore.platform.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.dto.ShopSetupBusinessInfoReqDTO;
import com.chainstore.platform.dto.ShopSetupFulfillmentReqDTO;
import com.chainstore.platform.dto.ShopSetupInventoryModeReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadRspDTO;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.service.ShopSetupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "开店初始化引导")
@RestController
@RequestMapping("/api/merchant/v1/shop-setup")
public class MerchantShopSetupController {

    private final ShopSetupService shopSetupService;

    public MerchantShopSetupController(ShopSetupService shopSetupService) {
        this.shopSetupService = shopSetupService;
    }

    @Operation(summary = "查询开店初始化进度")
    @GetMapping("/progress")
    public ApiResponse<ShopSetupProgressRspDTO> progress() {
        return ApiResponse.ok(shopSetupService.progress());
    }

    @Operation(summary = "保存经营信息（店铺名与 Logo）")
    @RequirePermission("shop-settings:edit")
    @PutMapping("/business-info")
    public ApiResponse<ShopSetupProgressRspDTO> updateBusinessInfo(@Valid @RequestBody ShopSetupBusinessInfoReqDTO request) {
        return ApiResponse.ok(shopSetupService.updateBusinessInfo(request));
    }

    @Operation(summary = "获取店铺 Logo 预签名上传地址")
    @RequirePermission("shop-settings:edit")
    @PostMapping("/logo-upload-url")
    public ApiResponse<ShopSetupLogoUploadRspDTO> createLogoUploadUrl(@Valid @RequestBody ShopSetupLogoUploadReqDTO request) {
        return ApiResponse.ok(shopSetupService.createLogoUploadUrl(request));
    }

    @Operation(summary = "锁定库存模式（共享库存自动创建总部仓）")
    @RequirePermission("shop-settings:edit")
    @PostMapping("/inventory-mode")
    public ApiResponse<ShopSetupProgressRspDTO> lockInventoryMode(@Valid @RequestBody ShopSetupInventoryModeReqDTO request) {
        return ApiResponse.ok(shopSetupService.lockInventoryMode(request));
    }

    @Operation(summary = "保存履约方式（快递 / 自提至少开启一种）")
    @RequirePermission("shop-settings:edit")
    @PutMapping("/fulfillment")
    public ApiResponse<ShopSetupProgressRspDTO> updateFulfillment(@Valid @RequestBody ShopSetupFulfillmentReqDTO request) {
        return ApiResponse.ok(shopSetupService.updateFulfillment(request));
    }
}
