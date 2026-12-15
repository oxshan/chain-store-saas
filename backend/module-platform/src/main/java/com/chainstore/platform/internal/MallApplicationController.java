package com.chainstore.platform.internal;

import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.internal.PlatformDtos.ApplicantSmsCodeRequest;
import com.chainstore.platform.internal.PlatformDtos.ApplicantSmsCodeResult;
import com.chainstore.platform.internal.PlatformDtos.ApplicationProgress;
import com.chainstore.platform.internal.PlatformDtos.ApplicationSubmitRequest;
import com.chainstore.platform.internal.PlatformDtos.ApplicationSubmitResult;
import com.chainstore.platform.internal.PlatformDtos.LicenseUploadRequest;
import com.chainstore.platform.internal.PlatformDtos.StatusQueryRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商户入驻申请（免登录）。申请时还没有店铺，所以路径里没有 shopCode。 */
@Tag(name = "商户入驻申请")
@RestController
@RequestMapping("/api/mall/v1/merchant-applications")
@SecurityRequirements
class MallApplicationController {

    private final ApplicationService service;

    MallApplicationController(ApplicationService service) {
        this.service = service;
    }

    @Operation(summary = "提交入驻申请", description = "同一手机号有待审核的申请时拒绝；上次被驳回的，在原申请上重新提交")
    @PostMapping
    ApiResponse<ApplicationSubmitResult> submit(@Valid @RequestBody ApplicationSubmitRequest request) {
        return ApiResponse.ok(service.submit(request));
    }

    @Operation(summary = "取营业执照的直传地址", description = "用 PUT 上传到返回的 url，并带上相同的 Content-Type，文件大小必须与声明的 size 相同（上限 10MB）；成功后把 key 作为 licenseFileKey 提交")
    @PostMapping("/license-upload-url")
    ApiResponse<PresignedUpload> licenseUploadUrl(@Valid @RequestBody LicenseUploadRequest request, HttpServletRequest http) {
        return ApiResponse.ok(service.licenseUploadUrl(request.contentType(), request.size(), http.getRemoteAddr()));
    }

    @Operation(summary = "获取查询进度用的短信验证码",
            description = "6 位，5 分钟有效。同一手机号 60 秒 1 次（122001，data.retryAfterSeconds 为还需等待的秒数）、"
                    + "每天 10 次（122002）；同一 IP 每小时 50 次（122003）")
    @PostMapping("/sms-code")
    ApiResponse<ApplicantSmsCodeResult> smsCode(@Valid @RequestBody ApplicantSmsCodeRequest request, HttpServletRequest http) {
        return ApiResponse.ok(new ApplicantSmsCodeResult(service.sendProgressCode(request.contactPhone(), http.getRemoteAddr())));
    }

    @Operation(summary = "查询审核进度（需短信验证码）",
            description = "验证码错误或过期返回 122004。返回该手机号最近一次申请的状态；被驳回的带出原表单（rejectedForm），供修改后重新提交")
    @PostMapping("/status-query")
    ApiResponse<ApplicationProgress> progress(@Valid @RequestBody StatusQueryRequest request) {
        return ApiResponse.ok(service.progress(request.contactPhone(), request.code()));
    }
}
