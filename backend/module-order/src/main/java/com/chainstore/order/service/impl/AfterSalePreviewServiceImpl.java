package com.chainstore.order.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.convert.AfterSalePreviewConvert;
import com.chainstore.order.dto.AfterSalePreviewReqDTO;
import com.chainstore.order.dto.AfterSalePreviewRspDTO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.service.AfterSalePreviewService;
import com.chainstore.order.service.RefundQuoteService;
import com.chainstore.platform.api.MerchantApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AfterSalePreviewServiceImpl implements AfterSalePreviewService {

    private final MerchantApi merchants;
    private final RefundQuoteService quotes;

    @Override
    public AfterSalePreviewRspDTO preview(String shopCode, long customerId, AfterSalePreviewReqDTO request) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> {
            var quote = quotes.quote(request.getShopOrderId(), customerId, AfterSaleType.valueOf(request.getType()),
                    AfterSalePreviewConvert.selections(request));
            return AfterSalePreviewConvert.response(quote);
        });
    }
}
