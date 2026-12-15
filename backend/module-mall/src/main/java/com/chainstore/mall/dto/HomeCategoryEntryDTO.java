package com.chainstore.mall.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 首页分类入口项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HomeCategoryEntryDTO {

    @NotBlank(message = "分类 ID 不能为空")
    @Size(max = 64, message = "分类 ID 长度不能超过 64")
    private String categoryId;

    @Size(max = 32, message = "分类名称不能超过 32 字")
    private String name;

    @Size(max = 255, message = "图标地址长度不能超过 255")
    private String iconKey;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String iconUrl;
}
