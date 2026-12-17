package com.chainstore.order.convert;

import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;

public final class AfterSaleRejectConvert {
    private AfterSaleRejectConvert() {
    }

    public static OrderOperateLog log(AfterSale sale, AfterSaleEvent event, String reason,
                                      long id, long staffId, LocalDateTime now) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(id);
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType(event.name());
        log.setOperatorType("STAFF");
        log.setOperatorId(staffId);
        String content = "{\"afterSaleId\":\"%s\",\"status\":\"%s\"}";
        log.setFromContent(content.formatted(sale.getId(), sale.getStatus()));
        log.setToContent(content.formatted(sale.getId(), "REJECTED"));
        log.setRemark(reason);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }
}
