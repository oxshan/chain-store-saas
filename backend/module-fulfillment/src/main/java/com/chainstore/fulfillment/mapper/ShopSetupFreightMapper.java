package com.chainstore.fulfillment.mapper;

import org.apache.ibatis.annotations.Mapper;

/** 开店初始化引导专用的运费模板计数 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShopSetupFreightMapper {

    int countActiveTemplates();
}
