package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 第 1 步：经营信息确认入参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupBusinessInfoReqDTO {

    @Schema(description = "店铺名称")
    @NotBlank(message = "店铺名称不能为空")
    @Size(max = 64, message = "店铺名称最长 64 个字符")
    private String name;

    @Schema(description = "店铺 Logo 对象 key（对象存储未配置时可为空）")
    @Size(max = 255, message = "Logo key 最长 255 个字符")
    private String logoKey;
}
