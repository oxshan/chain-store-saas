package com.chainstore.auth.internal.customer;

import com.chainstore.auth.internal.customer.CustomerDtos.LoginBySmsRequest;
import com.chainstore.auth.internal.customer.CustomerDtos.LoginResponse;
import com.chainstore.auth.internal.customer.CustomerDtos.SendSmsCodeRequest;
import com.chainstore.auth.internal.customer.CustomerDtos.SendSmsCodeResponse;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "顾客登录", description = "手机号验证码登录。顾客账号是平台级的，shopCode 只用于进入店铺上下文")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/auth")
public class CustomerAuthController {

    private final ShopAccess shops;
    private final VerificationCodeService codes;
    private final CustomerService customers;

    public CustomerAuthController(ShopAccess shops, VerificationCodeService codes, CustomerService customers) {
        this.shops = shops;
        this.codes = codes;
        this.customers = customers;
    }

    @Operation(summary = "获取短信验证码",
            description = "6 位，5 分钟有效。同一手机号 60 秒 1 次（122001，data.retryAfterSeconds 为还需等待的秒数）、"
                    + "每天 10 次（122002）；同一 IP 每小时 50 次（122003）")
    @PostMapping("/sms-code")
    public ApiResponse<SendSmsCodeResponse> sendSmsCode(@PathVariable String shopCode,
            @Valid @RequestBody SendSmsCodeRequest request, HttpServletRequest http) {
        shops.require(shopCode);
        // 这个接口只发顾客登录的验证码；其他场景（如入驻申请）有各自的接口
        if (request.scene() != SmsScene.LOGIN) {
            throw new BizException(CommonErrorCode.REQUEST_MALFORMED);
        }
        int retryAfter = codes.send(request.scene(), request.phone(), http.getRemoteAddr());
        return ApiResponse.ok(new SendSmsCodeResponse(retryAfter));
    }

    @Operation(summary = "验证码登录", description = "手机号未注册则自动注册。验证码错误或已过期返回 122004；输错 5 次后需重新获取")
    @PostMapping("/login-by-sms")
    public ApiResponse<LoginResponse> loginBySms(@PathVariable String shopCode, @Valid @RequestBody LoginBySmsRequest request) {
        return ApiResponse.ok(customers.loginBySms(shops.require(shopCode), request.phone(), request.code()));
    }
}
