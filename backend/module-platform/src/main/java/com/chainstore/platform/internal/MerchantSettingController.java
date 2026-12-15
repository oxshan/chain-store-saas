package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.internal.PlatformDtos.SettingsRequest;
import com.chainstore.platform.internal.PlatformDtos.SettingsView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "店铺设置")
@RestController
@RequestMapping("/api/merchant/v1/settings")
class MerchantSettingController {

    private final MerchantSettingService service;

    MerchantSettingController(MerchantSettingService service) {
        this.service = service;
    }

    @Operation(summary = "店铺设置")
    @GetMapping
    ApiResponse<SettingsView> get() {
        return ApiResponse.ok(service.get());
    }

    @Operation(summary = "修改店铺设置", description = "仅老板和总部管理员；库存模式只能设置一次，设置后锁定")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @PutMapping
    ApiResponse<SettingsView> update(@Valid @RequestBody SettingsRequest request) {
        return ApiResponse.ok(service.update(request));
    }
}
