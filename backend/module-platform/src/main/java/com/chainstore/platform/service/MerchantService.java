package com.chainstore.platform.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.MallShopRspDTO;
import com.chainstore.platform.dto.MerchantChangePlanReqDTO;
import com.chainstore.platform.dto.MerchantDetailRspDTO;
import com.chainstore.platform.dto.MerchantListItemRspDTO;
import com.chainstore.platform.dto.MerchantPageReqDTO;

/** 商户管理与店铺信息查询服务。 */
public interface MerchantService {

    /** 平台后台：商户分页列表。 */
    PageResult<MerchantListItemRspDTO> page(MerchantPageReqDTO query);

    /** 平台后台：商户详情（含用量与审计记录）。 */
    MerchantDetailRspDTO detail(long id);

    /** 平台后台：停用商户。 */
    void suspend(long id, String reason);

    /** 平台后台：恢复商户。 */
    void resume(long id);

    /** 平台后台：更换套餐或续期。 */
    void changePlan(long id, MerchantChangePlanReqDTO request);

    /** C 端：店铺基本信息（免登录）。 */
    MallShopRspDTO mallShop(String shopCode);
}
