package com.chainstore.mall.dto;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端店铺首页聚合响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallHomeRspDTO {

    private MallShopSummaryRspDTO shop;
    private MallStoreBriefRspDTO currentStore;

    @Builder.Default
    private List<HomeBannerDTO> banners = new ArrayList<>();

    private String notice;

    @Builder.Default
    private List<HomeCategoryEntryDTO> categoryEntries = new ArrayList<>();

    @Builder.Default
    private List<MallHomeProductGroupRspDTO> productGroups = new ArrayList<>();

    private LocalDateTime publishedAt;
}
