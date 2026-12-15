package com.chainstore.platform.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 店铺 Logo 预签名上传地址请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupLogoUploadReqDTO {

    @Schema(description = "文件类型：image/jpeg、image/png、image/webp")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String contentType;

    @Schema(description = "文件大小（字节），最大 5MB")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "文件不能为空")
    @Max(value = 5 * 1024 * 1024, message = "文件不能超过 5MB")
    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long size;
}
