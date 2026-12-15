package com.chainstore.payment.api;

/** 微信支付服务商模式下的子商户（PRD M7）。 */
public interface SubMerchantApi {

    /**
     * 为新开通的商户分配子商户号（{@code sub_mchid}）。
     *
     * @param shopCode 店铺编码
     * @return 子商户号，最长 32 个字符
     */
    String allocate(String shopCode);
}
