package com.chainstore.platform.internal;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.internal.PlatformDtos.LoginRequest;
import com.chainstore.platform.internal.PlatformDtos.LoginResult;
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
class PlatformAuthController {

    private final AdminAuthService service;

    PlatformAuthController(AdminAuthService service) {
        this.service = service;
    }

    @Operation(summary = "平台管理员登录（免登录）", description = "连续输错 5 次后该账号锁定 15 分钟")
    @SecurityRequirements
    @PostMapping("/login")
    ApiResponse<LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(service.login(request));
    }
}
