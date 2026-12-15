package com.chainstore.mall.service;

import com.chainstore.mall.dto.DecorationImageUploadReqDTO;
import com.chainstore.mall.dto.DecorationImageUploadRspDTO;
import com.chainstore.mall.dto.HomeConfigRspDTO;
import com.chainstore.mall.dto.HomeConfigSaveReqDTO;

/** 商户后台店铺首页装修服务。 */
public interface DecorationService {

    /** 获取当前商户的首页装修配置（未配置过返回默认空配置 + publishedAt=null）。 */
    HomeConfigRspDTO getHomeConfig();

    /** 保存并发布当前商户的首页装修配置。 */
    HomeConfigRspDTO saveAndPublishHomeConfig(HomeConfigSaveReqDTO request);

    /** 生成装修图片（轮播图 / 分类图标）的直传预签名地址。 */
    DecorationImageUploadRspDTO presignImageUpload(DecorationImageUploadReqDTO request);
}
