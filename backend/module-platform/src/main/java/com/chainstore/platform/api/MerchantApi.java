package com.chainstore.platform.api;

import java.util.Optional;

/**
 * 按商户 ID / shopCode 查商户，不依赖商户上下文（C 端进店、定时任务、平台后台用）。
 * 已经在商户上下文里的业务代码用 {@link MerchantInfoApi}、{@link MerchantSettingApi}。
 */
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
}
