package com.chainstore.platform.api;

/** 为新开通的商户分配微信支付子商户号（服务商模式，PRD M7）。由支付模块实现。 */
public interface SubMerchantAllocator {

    /**
     * @param shopCode 店铺编码
     * @return 子商户号（{@code sub_mchid}），最长 32 个字符
     */
    String allocate(String shopCode);
}
