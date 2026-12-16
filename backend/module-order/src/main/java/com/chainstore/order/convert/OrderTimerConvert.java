package com.chainstore.order.convert;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 订单定时流转状态更新与系统操作日志转换器。 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderTimerConvert {

    public static final String RECEIVE_TYPE_AUTO_TIMEOUT = "AUTO_TIMEOUT";
    public static final String RECEIVE_TYPE_EXPRESS_SIGNED = "EXPRESS_SIGNED";
    public static final String STATUS_EX_SIGNED_AUTO_CONFIRM = "SIGNED_AUTO_CONFIRM";
    public static final String STATUS_EX_PICKUP_OVERDUE = "PICKUP_OVERDUE";
    public static final String OPERATOR_TYPE_SYSTEM = "SYSTEM";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static OrderOperateLog markAutoReceived(
            Order order,
            long logId,
            LocalDateTime now,
            LocalDateTime expiredAt,
            String receiveType) {
        OrderStatus fromStatus = order.getStatus();
        String fromStatusEx = order.getStatusEx();
        order.setStatus(OrderStatus.RECEIVED);
        order.setStatusEx(null);
        order.setReceiveTime(now);
        order.setReceiveType(receiveType);
        order.setExpiredAt(expiredAt);
        order.setUpdatedAt(now);
        order.setUpdatedBy(null);

        ObjectNode fromNode = JSON.createObjectNode();
        fromNode.put("status", fromStatus.name());
        if (fromStatusEx != null) {
            fromNode.put("statusEx", fromStatusEx);
        }
        ObjectNode toNode = JSON.createObjectNode();
        toNode.put("status", OrderStatus.RECEIVED.name());
        toNode.put("receiveType", receiveType);

        return buildSystemLog(
                order,
                logId,
                "AUTO_CONFIRM_RECEIVE",
                JSON.writeValueAsString(fromNode),
                JSON.writeValueAsString(toNode),
                receiveType,
                now);
    }

    public static OrderOperateLog markSignedAutoConfirm(
            Order shop,
            long logId,
            LocalDateTime now,
            LocalDateTime previousExpiredAt,
            LocalDateTime newExpiredAt) {
        String previousStatusEx = shop.getStatusEx();
        shop.setExpiredAt(newExpiredAt);
        shop.setStatusEx(STATUS_EX_SIGNED_AUTO_CONFIRM);
        shop.setUpdatedAt(now);
        shop.setUpdatedBy(null);

        ObjectNode fromNode = JSON.createObjectNode();
        putNullable(fromNode, "expiredAt", previousExpiredAt == null ? null : previousExpiredAt.toString());
        putNullable(fromNode, "statusEx", previousStatusEx);

        ObjectNode toNode = JSON.createObjectNode();
        toNode.put("expiredAt", newExpiredAt.toString());
        toNode.put("statusEx", STATUS_EX_SIGNED_AUTO_CONFIRM);

        return buildSystemLog(
                shop,
                logId,
                "SIGNED_SHORTEN_CONFIRM",
                JSON.writeValueAsString(fromNode),
                JSON.writeValueAsString(toNode),
                STATUS_EX_SIGNED_AUTO_CONFIRM,
                now);
    }

    public static OrderOperateLog markAutoCompleted(
            Order order,
            long logId,
            LocalDateTime now) {
        OrderStatus fromStatus = order.getStatus();
        order.setStatus(OrderStatus.COMPLETED);
        order.setStatusEx(null);
        order.setCompleteTime(now);
        order.setExpiredAt(null);
        order.setUpdatedAt(now);
        order.setUpdatedBy(null);

        ObjectNode fromNode = JSON.createObjectNode();
        fromNode.put("status", fromStatus.name());
        ObjectNode toNode = JSON.createObjectNode();
        toNode.put("status", OrderStatus.COMPLETED.name());

        return buildSystemLog(
                order,
                logId,
                "AUTO_COMPLETE",
                JSON.writeValueAsString(fromNode),
                JSON.writeValueAsString(toNode),
                "AFTER_SALE_EXPIRED",
                now);
    }

    public static OrderOperateLog markPickupOverdue(
            Order shop,
            long logId,
            LocalDateTime now) {
        String previousStatusEx = shop.getStatusEx();
        shop.setStatusEx(STATUS_EX_PICKUP_OVERDUE);
        shop.setUpdatedAt(now);
        shop.setUpdatedBy(null);

        ObjectNode fromNode = JSON.createObjectNode();
        fromNode.put("status", shop.getStatus().name());
        putNullable(fromNode, "statusEx", previousStatusEx);

        ObjectNode toNode = JSON.createObjectNode();
        toNode.put("status", shop.getStatus().name());
        toNode.put("statusEx", STATUS_EX_PICKUP_OVERDUE);

        return buildSystemLog(
                shop,
                logId,
                "PICKUP_OVERDUE",
                JSON.writeValueAsString(fromNode),
                JSON.writeValueAsString(toNode),
                STATUS_EX_PICKUP_OVERDUE,
                now);
    }

    private static OrderOperateLog buildSystemLog(
            Order order,
            long logId,
            String operateType,
            String fromContent,
            String toContent,
            String remark,
            LocalDateTime now) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType(operateType);
        log.setOperatorType(OPERATOR_TYPE_SYSTEM);
        log.setOperatorId(null);
        log.setFromContent(fromContent);
        log.setToContent(toContent);
        log.setRemark(remark);
        log.setCreatedAt(now);
        log.setCreatedBy(null);
        return log;
    }

    private static void putNullable(ObjectNode node, String field, String value) {
        if (value == null) {
            node.putNull(field);
        } else {
            node.put(field, value);
        }
    }
}
