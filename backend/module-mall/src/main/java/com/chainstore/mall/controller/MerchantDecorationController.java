package com.chainstore.mall.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.mall.dto.DecorationImageUploadReqDTO;
import com.chainstore.mall.dto.DecorationImageUploadRspDTO;
import com.chainstore.mall.dto.HomeConfigRspDTO;
import com.chainstore.mall.dto.HomeConfigSaveReqDTO;
import com.chainstore.mall.service.DecorationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台：店铺首页装修配置。 */
@Tag(name = "店铺装修", description = "商户后台配置 C 端首页轮播图、店铺公告、分类入口与商品分组（所有门店共用一套）")
@RestController
@RequestMapping("/api/merchant/v1/decoration")
public class MerchantDecorationController {

    private final DecorationService decorationService;

    public MerchantDecorationController(DecorationService decorationService) {
        this.decorationService = decorationService;
    }

    @Operation(summary = "查询首页装修配置", description = "未配置过时返回默认空配置且 publishedAt=null")
    @GetMapping("/home")
    @RequirePermission("shop-settings:view")
    public ApiResponse<HomeConfigRspDTO> getHomeConfig() {
        return ApiResponse.ok(decorationService.getHomeConfig());
    }

    @Operation(summary = "保存并发布首页装修配置", description = "仅老板与总部管理员可操作；校验轮播图/分类/分组数量上限与链接协议安全")
    @PutMapping("/home")
    @RequirePermission("decoration:edit")
    public ApiResponse<HomeConfigRspDTO> saveAndPublish(@Valid @RequestBody HomeConfigSaveReqDTO request) {
        return ApiResponse.ok(decorationService.saveAndPublishHomeConfig(request));
    }

    @Operation(summary = "获取装修图片直传预签名地址", description = "支持 JPG/PNG/WEBP，单张不超过 5MB")
    @PostMapping("/images/upload-url")
    @RequirePermission("decoration:edit")
    public ApiResponse<DecorationImageUploadRspDTO> presignImageUpload(
            @Valid @RequestBody DecorationImageUploadReqDTO request) {
        return ApiResponse.ok(decorationService.presignImageUpload(request));
    }
}
