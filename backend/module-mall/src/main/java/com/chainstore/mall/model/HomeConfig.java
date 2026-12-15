package com.chainstore.mall.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 店铺首页装修配置（mall_home_config，每商户一份，各门店共用）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mall_home_config")
public class HomeConfig extends MerchantEntity {

    /** 轮播图 JSON 数组 */
    private String banners;

    /** 首页分类入口 JSON 数组 */
    private String categoryEntries;

    /** 店铺公告 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String notice;

    /** 首页商品分组 JSON 数组 */
    private String productGroups;

    /** 最近发布时间 */
    private LocalDateTime publishedAt;
}
