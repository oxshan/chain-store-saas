package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.product.dto.FilePresignReqDTO;
import com.chainstore.product.dto.FilePresignRspDTO;
import com.chainstore.product.service.ProductImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "文件上传", description = "商品图片直传对象存储（Bitiful public 桶）")
@RestController
@RequestMapping("/api/merchant/v1/files")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'STORE_MANAGER')")
public class MerchantFileController {

    private final ProductImageService images;

    public MerchantFileController(ProductImageService images) {
        this.images = images;
    }

    @Operation(summary = "申请图片直传地址",
            description = "返回预签名 PUT 地址；上传时 Content-Type 必须一致、内容长度必须等于 contentLength。"
                    + "对象存储未配置时返回 149001「对象存储未启用」")
    @PostMapping("/presign")
    public ApiResponse<FilePresignRspDTO> presign(@Valid @RequestBody FilePresignReqDTO req) {
        return ApiResponse.ok(images.presign(req));
    }
}
