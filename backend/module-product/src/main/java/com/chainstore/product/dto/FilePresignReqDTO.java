package com.chainstore.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 申请商品图片直传地址。 */
@Data
public class FilePresignReqDTO {

    @Schema(description = "文件类型：image/jpeg、image/png、image/webp", example = "image/jpeg")
    @NotBlank(message = "请提供文件类型")
    private String contentType;

    @Schema(description = "文件大小（字节），最大 5MB；上传内容必须正好是这么大")
    @NotNull(message = "请提供文件大小")
    @Min(value = 1, message = "文件不能为空")
    @Max(value = 5242880, message = "图片不能超过 5MB")
    private Long contentLength;
}
