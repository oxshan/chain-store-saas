package com.chainstore.order.controller;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.AfterSalePreviewReqDTO;
import com.chainstore.order.dto.AfterSalePreviewRspDTO;
import com.chainstore.order.service.AfterSalePreviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "顾客售后预览")
@RestController
@RequiredArgsConstructor
public class MallAfterSalePreviewController {

    private final AfterSalePreviewService service;

    @Operation(summary = "试算我的售后申请，不占用退款额度")
    @PreAuthorize("hasAuthority('REALM_CUSTOMER')")
    @PostMapping("/api/mall/v1/{shopCode}/after-sales/preview")
    public ApiResponse<AfterSalePreviewRspDTO> preview(
            @PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody AfterSalePreviewReqDTO request) {
        return ApiResponse.ok(service.preview(shopCode, user.userId(), request));
    }
}
