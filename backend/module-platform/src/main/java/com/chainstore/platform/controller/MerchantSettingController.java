package com.chainstore.platform.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.dto.MerchantSettingRspDTO;
import com.chainstore.platform.dto.MerchantSettingUpdateReqDTO;
import com.chainstore.platform.service.MerchantSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "店铺设置")
@RestController
@RequestMapping("/api/merchant/v1/settings")
public class MerchantSettingController {

    private final MerchantSettingService merchantSettingService;

    public MerchantSettingController(MerchantSettingService merchantSettingService) {
        this.merchantSettingService = merchantSettingService;
    }

    @Operation(summary = "店铺设置")
    @GetMapping
    public ApiResponse<MerchantSettingRspDTO> get() {
        return ApiResponse.ok(merchantSettingService.get());
    }

    @Operation(summary = "修改店铺设置", description = "仅老板和总部管理员；库存模式只能设置一次，设置后锁定")
    @RequirePermission("shop-settings:edit")
    @PutMapping
    public ApiResponse<MerchantSettingRspDTO> update(@Valid @RequestBody MerchantSettingUpdateReqDTO request) {
        return ApiResponse.ok(merchantSettingService.update(request));
    }
}
