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

/** 营业执照预签名上传地址请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LicenseUploadReqDTO {

    @Schema(description = "文件类型：image/jpeg、image/png、application/pdf")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String contentType;

    @Schema(description = "文件大小（字节），最大 10MB；上传的文件必须正好是这个大小")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "文件不能为空")
    @Max(value = 10 * 1024 * 1024, message = "文件不能超过 10MB")
    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long size;
}
