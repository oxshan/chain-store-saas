package com.chainstore.order.convert;

import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.dto.AfterSalePreviewItemRspDTO;
import com.chainstore.order.dto.AfterSalePreviewReqDTO;
import com.chainstore.order.dto.AfterSalePreviewRspDTO;
import java.util.List;

public final class AfterSalePreviewConvert {

    private AfterSalePreviewConvert() {
    }

    public static List<AfterSaleSelectionBO> selections(AfterSalePreviewReqDTO request) {
        return request.getItems().stream()
                .map(item -> new AfterSaleSelectionBO(item.getItemOrderId(), item.getQuantity()))
                .toList();
    }

    public static AfterSalePreviewRspDTO response(RefundQuoteBO quote) {
        var items = quote.getItems().stream()
                .map(line -> new AfterSalePreviewItemRspDTO(line.getItemOrderId(), line.getAvailableQuantity(),
                        line.getQuantity(), line.getRefundAmount(), line.getRefundPoints()))
                .toList();
        return new AfterSalePreviewRspDTO(items, quote.getFreightAmount(), quote.getRefundAmount(),
                quote.getRefundPoints());
    }
}
