package com.chainstore.mall.dto;

import com.chainstore.mall.enums.BannerLinkType;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 轮播图跳转链接配置。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerLinkDTO {

    private BannerLinkType type;

    @Size(max = 64, message = "目标 ID 长度不能超过 64")
    private String id;

    @Size(max = 512, message = "跳转地址长度不能超过 512")
    private String url;
}
