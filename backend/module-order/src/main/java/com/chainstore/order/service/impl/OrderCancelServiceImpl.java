package com.chainstore.order.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.service.OrderCancelService;
import com.chainstore.platform.api.MerchantApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OrderCancelServiceImpl implements OrderCancelService {

    private final MerchantApi merchants;
    private final OrderLifecycleApi lifecycle;

    @Override
    public void cancelByBuyer(String shopCode, long payOrderId, long customerId) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        MerchantContext.runAs(merchantId,
                () -> lifecycle.cancelUnpaid(payOrderId, "BUYER_CANCEL", "CUSTOMER", customerId));
    }
}
