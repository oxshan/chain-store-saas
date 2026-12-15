package com.chainstore.payment.internal;

import com.chainstore.platform.api.SubMerchantAllocator;
import org.springframework.stereotype.Service;

/**
 * 占位实现（issue #1）：微信支付模拟服务（F12）完成前，子商户号写成 {@code MOCK-<shopCode>}。
 * F12 把它换成调用模拟服务分配。
 */
@Service
class PlaceholderSubMerchantAllocator implements SubMerchantAllocator {

    @Override
    public String allocate(String shopCode) {
        return "MOCK-" + shopCode;
    }
}
