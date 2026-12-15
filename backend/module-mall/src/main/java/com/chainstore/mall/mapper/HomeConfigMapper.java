package com.chainstore.mall.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mall.model.HomeConfig;
import org.apache.ibatis.annotations.Mapper;

/** 店铺首页装修配置 Mapper。SQL 在 {@code resources/mapper/mall/HomeConfigMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface HomeConfigMapper extends BaseMapper<HomeConfig> {

    /** 查询当前商户的首页装修配置；未配置过返回 null。 */
    HomeConfig selectCurrent();
}
