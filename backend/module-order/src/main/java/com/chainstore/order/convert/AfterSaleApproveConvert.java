package com.chainstore.order.convert;

import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;

public final class AfterSaleApproveConvert {
    private AfterSaleApproveConvert() {
    }

    public static OrderOperateLog log(AfterSale sale, String returnAddress,
                                      long id, long staffId, LocalDateTime now) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(id);
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType(AfterSaleEvent.APPROVE.name());
        log.setOperatorType("STAFF");
        log.setOperatorId(staffId);
        String content = "{\"afterSaleId\":\"%s\",\"status\":\"%s\"}";
        log.setFromContent(content.formatted(sale.getId(), sale.getStatus()));
        log.setToContent(content.formatted(sale.getId(), AfterSaleStatus.PENDING_RETURN));
        log.setRemark(returnAddress);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }
}
