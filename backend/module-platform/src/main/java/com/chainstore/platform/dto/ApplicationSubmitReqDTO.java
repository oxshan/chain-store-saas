package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请提交请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationSubmitReqDTO {

    @Schema(description = "企业 / 个体主体名称")
    @NotBlank(message = "不能为空")
    @Size(max = 128, message = "最长 128 个字符")
    private String companyName;

    @Schema(description = "统一社会信用代码，18 位")
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "[0-9A-Z]{18}", message = "应为 18 位数字或大写字母")
    private String licenseNo;

    @Schema(description = "营业执照对象 key（先调 license-upload-url 取上传地址，上传成功后提交返回的 key）")
    @Size(max = 255, message = "最长 255 个字符")
    private String licenseFileKey;

    @Schema(description = "联系人")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String contactName;

    @Schema(description = "联系人手机号")
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确")
    private String contactPhone;

    @Schema(description = "拟开店铺名称")
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    private String shopName;

    @Schema(description = "经营模式：SINGLE 单店 / CHAIN 连锁")
    @NotNull(message = "不能为空")
    private BusinessMode businessMode;
}
