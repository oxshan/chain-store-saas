package com.chainstore.mall.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 首页轮播图项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HomeBannerDTO {

    @NotBlank(message = "轮播图图片地址不能为空")
    @Size(max = 255, message = "图片地址长度不能超过 255")
    private String imageKey;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String imageUrl;

    @Size(max = 64, message = "轮播图标题不能超过 64 字")
    private String title;

    @Size(max = 128, message = "轮播图副标题不能超过 128 字")
    private String subtitle;

    @Valid
    private BannerLinkDTO link;
}
