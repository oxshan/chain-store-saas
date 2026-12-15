package com.chainstore.platform.api;

/** 当前商户的基本信息（只读）。 */
public interface MerchantInfoApi {

    /**
     * 当前商户上下文（{@code MerchantContext}）对应的商户。
     *
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND} 上下文里的商户不存在
     */
    CurrentMerchant current();
}
