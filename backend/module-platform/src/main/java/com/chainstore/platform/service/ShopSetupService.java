package com.chainstore.platform.service;

import com.chainstore.platform.dto.ShopSetupBusinessInfoReqDTO;
import com.chainstore.platform.dto.ShopSetupFulfillmentReqDTO;
import com.chainstore.platform.dto.ShopSetupInventoryModeReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadRspDTO;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;

/** 开店初始化引导服务。 */
public interface ShopSetupService {

    /** 查询当前商户（来自 MerchantContext）的开店初始化进度。 */
    ShopSetupProgressRspDTO progress();

    /** 更新第 1 步经营信息（店铺名称、Logo）。 */
    ShopSetupProgressRspDTO updateBusinessInfo(ShopSetupBusinessInfoReqDTO request);

    /** 生成店铺 Logo 预签名上传地址。 */
    ShopSetupLogoUploadRspDTO createLogoUploadUrl(ShopSetupLogoUploadReqDTO request);

    /** 第 2 步：锁定库存模式（共享模式自动触发总部仓初始化）。 */
    ShopSetupProgressRspDTO lockInventoryMode(ShopSetupInventoryModeReqDTO request);

    /** 第 3 步：保存履约方式开关（至少开启一种）。 */
    ShopSetupProgressRspDTO updateFulfillment(ShopSetupFulfillmentReqDTO request);
}
