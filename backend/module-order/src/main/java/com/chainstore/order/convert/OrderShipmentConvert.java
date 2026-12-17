package com.chainstore.order.convert;

import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.dto.OrderShipmentItemRspDTO;
import com.chainstore.order.dto.OrderShipmentRspDTO;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 分包发货 DTO 与操作日志转换。 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderShipmentConvert {

    public static final String STATUS_EX_PARTIAL_SHIPPED = "PARTIAL_SHIPPED";

    public static OrderShipmentRspDTO toRsp(ShipmentDTO shipment, Order shop, boolean allShipped) {
        List<OrderShipmentItemRspDTO> items = shipment.getItems() == null
                ? List.of()
                : shipment.getItems().stream().map(OrderShipmentConvert::toItemRsp).toList();
        return OrderShipmentRspDTO.builder()
                .shipmentId(shipment.getId())
                .shopOrderId(shop.getId())
                .shopOrderNo(shop.getOrderNo())
                .packageSeq(shipment.getPackageSeq())
                .companyCode(shipment.getCompanyCode())
                .companyName(shipment.getCompanyName())
                .waybillNo(shipment.getWaybillNo())
                .shippedAt(shipment.getShippedAt())
                .shippedBy(shipment.getShippedBy())
                .orderStatus(shop.getStatus())
                .statusEx(shop.getStatusEx())
                .allShipped(allShipped)
                .items(items)
                .build();
    }

    public static OrderOperateLog markShipped(
            Order order,
            long logId,
            LocalDateTime now,
            LocalDateTime shippedAt,
            LocalDateTime expiredAt,
            Long staffId,
            String remark) {
        OrderStatus fromStatus = order.getStatus();
        String fromEx = order.getStatusEx();
        order.setStatus(OrderStatus.SHIPPED);
        order.setStatusEx(null);
        order.setShipTime(shippedAt);
        order.setExpiredAt(expiredAt);
        order.setUpdatedAt(now);
        order.setUpdatedBy(staffId);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("SHIP");
        log.setOperatorType(staffId == null ? "SYSTEM" : "STAFF");
        log.setOperatorId(staffId);
        log.setFromContent(formatState(fromStatus, fromEx));
        log.setToContent("{\"status\":\"SHIPPED\"}");
        log.setRemark(remark);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }

    public static OrderOperateLog closeRefundedItem(Order item, long logId, LocalDateTime now) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(item.getId());
        log.setLevel(item.getLevel());
        log.setOperateType("CLOSE");
        log.setOperatorType("SYSTEM");
        log.setFromContent(formatState(item.getStatus(), item.getStatusEx()));
        log.setToContent("{\"status\":\"CLOSED\",\"reverseStatus\":\"REFUNDED\"}");
        log.setRemark("未发货商品已全部仅退款");
        log.setCreatedAt(now);
        item.setStatus(OrderStatus.CLOSED);
        item.setStatusEx(null);
        item.setUpdatedAt(now);
        item.setUpdatedBy(null);
        return log;
    }

    public static OrderOperateLog markPartialShipped(
            Order order,
            long logId,
            LocalDateTime now,
            long staffId,
            String remark) {
        OrderStatus fromStatus = order.getStatus();
        String fromEx = order.getStatusEx();
        order.setStatusEx(STATUS_EX_PARTIAL_SHIPPED);
        if (order.getShipTime() == null) {
            order.setShipTime(now);
        }
        order.setUpdatedAt(now);
        order.setUpdatedBy(staffId);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("PARTIAL_SHIP");
        log.setOperatorType("STAFF");
        log.setOperatorId(staffId);
        log.setFromContent(formatState(fromStatus, fromEx));
        log.setToContent("{\"status\":\"PAID\",\"statusEx\":\"PARTIAL_SHIPPED\"}");
        log.setRemark(remark);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }

    private static OrderShipmentItemRspDTO toItemRsp(ShipmentItemDTO item) {
        return OrderShipmentItemRspDTO.builder()
                .id(item.getId())
                .itemOrderId(item.getItemOrderId())
                .quantity(item.getQuantity())
                .build();
    }

    private static String formatState(OrderStatus status, String statusEx) {
        if (statusEx == null || statusEx.isBlank()) {
            return "{\"status\":\"" + status.name() + "\"}";
        }
        return "{\"status\":\"" + status.name() + "\",\"statusEx\":\"" + statusEx + "\"}";
    }
}
