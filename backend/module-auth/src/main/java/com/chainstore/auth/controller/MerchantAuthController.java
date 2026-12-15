package com.chainstore.auth.controller;

import com.chainstore.auth.dto.MerchantOptionRspDTO;
import com.chainstore.auth.dto.MerchantSessionRspDTO;
import com.chainstore.auth.dto.SelectMerchantReqDTO;
import com.chainstore.auth.dto.StaffLoginRspDTO;
import com.chainstore.auth.dto.StaffPasswordLoginReqDTO;
import com.chainstore.auth.dto.StaffSmsCodeReqDTO;
import com.chainstore.auth.dto.StaffSmsCodeRspDTO;
import com.chainstore.auth.dto.StaffSmsLoginReqDTO;
import com.chainstore.auth.dto.SwitchMerchantReqDTO;
import com.chainstore.auth.service.StaffAuthService;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.annotation.CurrentSecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商户后台登录", description = "手机号 + 密码 / 短信验证码登录 → 选择商户 → 商户 token。入驻时创建的老板账号没有密码，首次用验证码登录")
@RestController
@RequestMapping("/api/merchant/v1/auth")
public class MerchantAuthController {

    private final StaffAuthService service;

    public MerchantAuthController(StaffAuthService service) {
        this.service = service;
    }

    @Operation(summary = "密码登录（免登录）",
            description = "账号只属于一个可进入的商户时直接返回 session；否则返回商户列表和 ticket，再调 select-merchant。"
                    + "账号不存在、未设置密码、密码错误统一返回 121002；同一手机号 15 分钟内输错 5 次锁定（121003）")
    @SecurityRequirements
    @PostMapping("/login")
    public ApiResponse<StaffLoginRspDTO> login(@Valid @RequestBody StaffPasswordLoginReqDTO request) {
        return ApiResponse.ok(service.loginByPassword(request.getPhone(), request.getPassword()));
    }

    @Operation(summary = "获取登录验证码（免登录）",
            description = "6 位，5 分钟有效；频控同顾客验证码（122001–122003）。手机号不是员工时不发送，但返回同样的结果")
    @SecurityRequirements
    @PostMapping("/sms-code")
    public ApiResponse<StaffSmsCodeRspDTO> sendSmsCode(@Valid @RequestBody StaffSmsCodeReqDTO request, HttpServletRequest http) {
        return ApiResponse.ok(new StaffSmsCodeRspDTO(service.sendLoginCode(request.getPhone(), http.getRemoteAddr())));
    }

    @Operation(summary = "验证码登录（免登录）", description = "返回同密码登录。验证码错误或已过期 122004")
    @SecurityRequirements
    @PostMapping("/login-by-sms")
    public ApiResponse<StaffLoginRspDTO> loginBySms(@Valid @RequestBody StaffSmsLoginReqDTO request) {
        return ApiResponse.ok(service.loginBySms(request.getPhone(), request.getCode()));
    }

    @Operation(summary = "选择商户（免登录，凭 ticket）",
            description = "ticket 过期 121005；不是该商户员工、员工已停用、商户已被平台停用 121006。套餐到期的商户可以进入")
    @SecurityRequirements
    @PostMapping("/select-merchant")
    public ApiResponse<MerchantSessionRspDTO> selectMerchant(@Valid @RequestBody SelectMerchantReqDTO request) {
        return ApiResponse.ok(service.selectMerchant(request.getTicket(), request.getMerchantId()));
    }

    @Operation(summary = "我所属的商户", description = "顶部切换商户用")
    @GetMapping("/merchants")
    public ApiResponse<List<MerchantOptionRspDTO>> merchants() {
        return ApiResponse.ok(service.myMerchants());
    }

    @Operation(summary = "切换商户", description = "签发目标商户的 token，当前 token 作废")
    @PostMapping("/switch-merchant")
    public ApiResponse<MerchantSessionRspDTO> switchMerchant(@Valid @RequestBody SwitchMerchantReqDTO request,
            @CurrentSecurityContext(expression = "authentication.credentials") Jwt jwt) {
        return ApiResponse.ok(service.switchMerchant(jwt, request.getMerchantId()));
    }

    @Operation(summary = "刷新 token", description = "签发新 token（重新计算有效期），当前 token 作废")
    @PostMapping("/refresh")
    public ApiResponse<MerchantSessionRspDTO> refresh(@AuthenticationPrincipal LoginUser user,
            @CurrentSecurityContext(expression = "authentication.credentials") Jwt jwt) {
        return ApiResponse.ok(service.refresh(user, jwt));
    }

    @Operation(summary = "退出登录", description = "当前 token 立即作废")
    @PostMapping("/logout")
    public ApiResponse<Void> logout(@CurrentSecurityContext(expression = "authentication.credentials") Jwt jwt) {
        service.logout(jwt);
        return ApiResponse.ok(null);
    }
}
