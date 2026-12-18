package com.chainstore.order.convert;

import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;

public final class AfterSaleCreateConvert {

    private AfterSaleCreateConvert() {
    }

    public static List<AfterSaleSelectionBO> selections(AfterSaleCreateReqDTO request) {
        return request.getItems().stream()
                .map(item -> new AfterSaleSelectionBO(item.getItemOrderId(), item.getQuantity()))
                .toList();
    }

    public static String normalizeReason(String reason) {
        return reason == null ? null : reason.strip();
    }

    public static String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String stripped = description.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    public static AfterSaleCreateRspDTO response(AfterSaleApplicationBO application, AfterSaleType type,
                                                 AfterSaleStatus finalStatus) {
        return AfterSaleCreateRspDTO.builder()
                .id(application.getAfterSaleId())
                .afterSaleNo(application.getAfterSaleNo())
                .type(type)
                .status(finalStatus)
                .refundAmount(application.getRefundAmount())
                .refundPoints(application.getRefundPoints())
                .build();
    }
}
