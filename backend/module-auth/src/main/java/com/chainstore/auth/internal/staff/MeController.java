package com.chainstore.auth.internal.staff;

import com.chainstore.auth.internal.staff.StaffDtos.ChangePasswordRequest;
import com.chainstore.auth.internal.staff.StaffDtos.MeContext;
import com.chainstore.auth.internal.staff.StaffDtos.MerchantSession;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "当前员工")
@RestController
@RequestMapping("/api/merchant/v1/me")
class MeController {

    private final StaffAuthService service;

    MeController(StaffAuthService service) {
        this.service = service;
    }

    @Operation(summary = "当前上下文", description = "当前商户、角色、可访问门店、权限点；前端据此渲染导航、门店切换和只读状态")
    @GetMapping("/context")
    ApiResponse<MeContext> context(@AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(service.context(user));
    }

    @Operation(summary = "设置 / 修改密码",
            description = "已有密码时必须带原密码（122012 / 121007）；首次设置不需要。成功后该账号在所有商户的其他登录全部失效，返回当前会话的新 token")
    @PutMapping("/password")
    ApiResponse<MerchantSession> changePassword(@AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.ok(service.changePassword(user, request));
    }
}
