package com.chainstore.order.service.impl;

import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.convert.OrderPreviewConvert;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.dto.OrderPreviewRspDTO;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.order.service.OrderPreviewService;
import com.chainstore.platform.api.MerchantApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderPreviewServiceImpl implements OrderPreviewService {

    private final MerchantApi merchants;
    private final OrderCheckoutService checkout;
    private final ObjectProvider<ObjectStorage> storage;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public OrderPreviewRspDTO preview(String shopCode, long customerId, OrderPreviewReqDTO request) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> {
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai"));
            CheckoutBO result = checkout.prepare(customerId, request, now);
            return OrderPreviewConvert.response(request, result, storage);
        });
    }
}
