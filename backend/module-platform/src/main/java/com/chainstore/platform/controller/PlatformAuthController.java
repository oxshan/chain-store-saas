package com.chainstore.platform.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.dto.PlatformLoginReqDTO;
import com.chainstore.platform.dto.PlatformLoginRspDTO;
import com.chainstore.platform.service.AdminAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "平台登录")
@RestController
@RequestMapping("/api/platform/v1/auth")
public class PlatformAuthController {

    private final AdminAuthService adminAuthService;

    public PlatformAuthController(AdminAuthService adminAuthService) {
        this.adminAuthService = adminAuthService;
    }

    @Operation(summary = "平台管理员登录（免登录）", description = "连续输错 5 次后该账号锁定 15 分钟")
    @SecurityRequirements
    @PostMapping("/login")
    public ApiResponse<PlatformLoginRspDTO> login(@Valid @RequestBody PlatformLoginReqDTO request) {
        return ApiResponse.ok(adminAuthService.login(request));
    }
}
