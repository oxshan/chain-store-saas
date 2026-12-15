package com.chainstore.platform.api;

/** 当前商户的经营设置（只读）。订单、会员积分、定时任务等模块用。 */
public interface MerchantSettingApi {

    /**
     * 当前商户上下文（{@code MerchantContext}）对应商户的设置。每次都读库，设置修改后立即生效。
     *
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND} 上下文里的商户不存在
     */
    MerchantSettings current();
}
