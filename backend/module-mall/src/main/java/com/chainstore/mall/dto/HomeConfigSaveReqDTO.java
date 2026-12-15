package com.chainstore.mall.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 保存并发布店铺首页装修配置请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HomeConfigSaveReqDTO {

    @Builder.Default
    private List<@Valid HomeBannerDTO> banners = new ArrayList<>();

    @Builder.Default
    private List<@Valid HomeCategoryEntryDTO> categoryEntries = new ArrayList<>();

    @Size(max = 255, message = "店铺公告不能超过 255 字")
    private String notice;

    @Builder.Default
    private List<@Valid HomeProductGroupDTO> productGroups = new ArrayList<>();
}
