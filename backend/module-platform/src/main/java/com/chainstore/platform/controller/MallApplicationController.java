package com.chainstore.platform.controller;

import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.platform.dto.ApplicantSmsCodeReqDTO;
import com.chainstore.platform.dto.ApplicantSmsCodeRspDTO;
import com.chainstore.platform.dto.ApplicationProgressRspDTO;
import com.chainstore.platform.dto.ApplicationStatusQueryReqDTO;
import com.chainstore.platform.dto.ApplicationSubmitReqDTO;
import com.chainstore.platform.dto.ApplicationSubmitRspDTO;
import com.chainstore.platform.dto.LicenseUploadReqDTO;
import com.chainstore.platform.service.ApplicationService;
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
public class MallApplicationController {

    private final ApplicationService applicationService;

    public MallApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @Operation(summary = "提交入驻申请", description = "同一手机号有待审核的申请时拒绝；上次被驳回的，在原申请上重新提交")
    @PostMapping
    public ApiResponse<ApplicationSubmitRspDTO> submit(@Valid @RequestBody ApplicationSubmitReqDTO request) {
        return ApiResponse.ok(applicationService.submit(request));
    }

    @Operation(summary = "取营业执照的直传地址", description = "用 PUT 上传到返回的 url，并带上相同的 Content-Type，文件大小必须与声明的 size 相同（上限 10MB）；成功后把 key 作为 licenseFileKey 提交")
    @PostMapping("/license-upload-url")
    public ApiResponse<PresignedUpload> licenseUploadUrl(
            @Valid @RequestBody LicenseUploadReqDTO request, HttpServletRequest http) {
        return ApiResponse.ok(
                applicationService.licenseUploadUrl(request.getContentType(), request.getSize(), http.getRemoteAddr()));
    }

    @Operation(summary = "获取查询进度用的短信验证码",
            description = "6 位，5 分钟有效。同一手机号 60 秒 1 次（122001，data.retryAfterSeconds 为还需等待的秒数）、"
                    + "每天 10 次（122002）；同一 IP 每小时 50 次（122003）")
    @PostMapping("/sms-code")
    public ApiResponse<ApplicantSmsCodeRspDTO> smsCode(
            @Valid @RequestBody ApplicantSmsCodeReqDTO request, HttpServletRequest http) {
        int retryAfter = applicationService.sendProgressCode(request.getContactPhone(), http.getRemoteAddr());
        return ApiResponse.ok(ApplicantSmsCodeRspDTO.builder().retryAfterSeconds(retryAfter).build());
    }

    @Operation(summary = "查询审核进度（需短信验证码）",
            description = "验证码错误或过期返回 122004。返回该手机号最近一次申请的状态；被驳回的带出原表单（rejectedForm），供修改后重新提交")
    @PostMapping("/status-query")
    public ApiResponse<ApplicationProgressRspDTO> progress(@Valid @RequestBody ApplicationStatusQueryReqDTO request) {
        return ApiResponse.ok(applicationService.progress(request.getContactPhone(), request.getCode()));
    }
}
