package com.chainstore.platform.api;

import java.util.Optional;

/** 商户信息对其他模块暴露的接口。这些方法读的是平台级表，不依赖商户上下文。 */
public interface MerchantApi {

    /**
     * C 端按路径里的 shopCode 找到正常营业的商户；之后用 {@code MerchantContext.callAs(info.id(), ...)} 访问商户数据。
     *
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#SHOP_NOT_FOUND} 店铺不存在；
     *         {@link PlatformErrorCode#MERCHANT_SUSPENDED} 商户已停用或套餐已到期
     */
    MerchantInfo requireOpenShop(String shopCode);

    Optional<MerchantInfo> find(long merchantId);

    /**
     * 商户当前套餐的限额，门店（M2）、商品（M3）新增前校验用。
     *
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND}
     */
    PlanLimits planLimits(long merchantId);

    /**
     * 商户配置（未支付取消时间、积分比例等）。
     *
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND}
     */
    MerchantSettingInfo settings(long merchantId);
}
