package com.chainstore.platform.service;

import com.chainstore.platform.dto.MerchantSettingRspDTO;
import com.chainstore.platform.dto.MerchantSettingUpdateReqDTO;

/** 商户后台店铺设置服务。 */
public interface MerchantSettingService {

    /** 查询当前商户（来自 MerchantContext）的店铺设置。 */
    MerchantSettingRspDTO get();

    /** 更新当前商户的店铺设置。 */
    MerchantSettingRspDTO update(MerchantSettingUpdateReqDTO request);
}
