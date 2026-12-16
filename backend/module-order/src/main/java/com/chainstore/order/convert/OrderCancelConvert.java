package com.chainstore.order.convert;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderCancelConvert {

    public static OrderOperateLog cancel(Order order, long logId, LocalDateTime now, String reason,
            String operatorType, Long operatorId) {
        order.setStatus(OrderStatus.CANCELED);
        order.setCancelTime(now);
        order.setCancelReason(reason);
        order.setExpiredAt(null);
        order.setUpdatedAt(now);
        order.setUpdatedBy(operatorId);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("STATUS_CHANGE");
        log.setOperatorType(operatorType);
        log.setOperatorId(operatorId);
        log.setFromContent("{\"status\":\"CREATED\"}");
        log.setToContent("{\"status\":\"CANCELED\"}");
        log.setRemark(reason);
        log.setCreatedAt(now);
        log.setCreatedBy(operatorId);
        return log;
    }
}
