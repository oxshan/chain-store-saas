package com.chainstore.payment.service.impl;

import com.chainstore.platform.api.SubMerchantAllocator;

/**
 * 兜底占位实现：未启用模拟子商户号分配（如测试环境 {@code provider=none} 或 {@code mock-sub-merchant=false}）时，
 * 由配置类装配，返回 {@code MOCK-<shopCode>}。
 */
public class PlaceholderSubMerchantAllocator implements SubMerchantAllocator {

    @Override
    public String allocate(String shopCode) {
        return "MOCK-" + shopCode;
    }
}
