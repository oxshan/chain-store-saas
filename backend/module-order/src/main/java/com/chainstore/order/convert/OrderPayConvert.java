package com.chainstore.order.convert;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderPayConvert {

    public static PayOrderSummaryDTO summary(Order pay) {
        return PayOrderSummaryDTO.builder()
                .payOrderId(pay.getId())
                .payOrderNo(pay.getOrderNo())
                .merchantId(pay.getMerchantId())
                .customerId(pay.getCustomerId())
                .payAmount(pay.getPayAmount())
                .expiredAt(pay.getExpiredAt())
                .status(pay.getStatus())
                .build();
    }

    public static OrderOperateLog paid(Order order, long logId, LocalDateTime now, LocalDateTime paidAt, String payNo) {
        order.setStatus(OrderStatus.PAID);
        order.setPayTime(paidAt);
        order.setExpiredAt(null);
        order.setUpdatedAt(now);
        order.setUpdatedBy(null);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("STATUS_CHANGE");
        log.setOperatorType("SYSTEM");
        log.setFromContent("{\"status\":\"CREATED\"}");
        log.setToContent("{\"status\":\"PAID\"}");
        log.setRemark(payNo);
        log.setCreatedAt(now);
        return log;
    }
}
