package com.chainstore.platform.api;

/** 商户微信子商户号只读查询契约。 */
public interface SubMerchantQueryApi {

    /**
     * 按商户 ID 查询微信子商户号（{@code plat_merchant.wx_sub_mchid}）。
     *
     * <p>只读，不要求事务；商户存在但尚未配置子商户号时返回 {@code null}，由调用方按业务规则处理。
     *
     * @param merchantId 商户 ID
     * @return 子商户号，未配置时为 {@code null}
     * @throws com.chainstore.common.error.BizException {@link PlatformErrorCode#MERCHANT_NOT_FOUND} 商户不存在或已删除
     */
    String requireSubMchid(long merchantId);
}
