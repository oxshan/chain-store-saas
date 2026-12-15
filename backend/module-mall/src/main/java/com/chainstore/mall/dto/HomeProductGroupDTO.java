package com.chainstore.mall.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 首页商品分组配置。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HomeProductGroupDTO {

    @NotBlank(message = "分组标题不能为空")
    @Size(max = 32, message = "分组标题不能超过 32 字")
    private String title;

    @Builder.Default
    private List<String> hqProductIds = new ArrayList<>();
}
