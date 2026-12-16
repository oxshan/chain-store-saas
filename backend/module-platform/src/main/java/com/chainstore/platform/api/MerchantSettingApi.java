package com.chainstore.platform.api;

/** 当前商户的经营设置，供订单、会员积分、定时任务等模块使用。 */
public interface MerchantSettingApi {

    /**
     * 当前商户上下文（{@code MerchantContext}）对应商户的设置。每次都读库，设置修改后立即生效。
     * 缺少配置行时会补建并加锁读取，试算等只读场景请用 {@link #currentReadOnly()}。
     *
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND} 上下文里的商户不存在
     */
    MerchantSettings current();

    /**
     * 普通查询当前商户的设置，不加行锁，不写库。缺少配置行时仅在内存使用默认值，
     * 履约开关和库存模式仍取自商户。查询异常直接抛出。
     *
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND} 上下文里的商户不存在
     */
    MerchantSettings currentReadOnly();
}
