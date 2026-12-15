package com.chainstore.mall.dto;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台店铺首页装修配置响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HomeConfigRspDTO {

    @Builder.Default
    private List<HomeBannerDTO> banners = new ArrayList<>();

    @Builder.Default
    private List<HomeCategoryEntryDTO> categoryEntries = new ArrayList<>();

    private String notice;

    @Builder.Default
    private List<HomeProductGroupDTO> productGroups = new ArrayList<>();

    private LocalDateTime publishedAt;
}
