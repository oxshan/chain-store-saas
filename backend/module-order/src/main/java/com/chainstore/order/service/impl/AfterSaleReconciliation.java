package com.chainstore.order.service.impl;

import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class AfterSaleReconciliation {

    private static final Set<String> KNOWN = Set.of("NONE", "IN_PROGRESS", "PARTIAL_REFUNDED", "REFUNDED");

    private AfterSaleReconciliation() {
    }

    static AfterSaleReviewBO review(Order shop, Order pay, List<Order> items,
                                    List<AfterSale> sales, List<AfterSaleItem> lines) {
        require(shop.getFreightAmount() != null && pay != null && pay.getLevel() == OrderLevel.PAY
                && pay.getId().equals(shop.getPayOrderId())
                && pay.getId().equals(shop.getParentOrderId()) && sameOwner(shop, pay)
                && shop.getQuantity().equals(pay.getQuantity()) && shop.getPayAmount().equals(pay.getPayAmount())
                && shop.getPointsUsed().equals(pay.getPointsUsed())
                && shop.getFreightAmount().equals(pay.getFreightAmount()));
        AfterSaleHistory history = AfterSaleHistory.from(shop, sales, lines);
        Map<Long, Order> byId = new HashMap<>();
        long quantity = 0;
        long cash = shop.getFreightAmount();
        long points = 0;
        for (Order item : items) {
            require(item.getLevel() == OrderLevel.ITEM && shop.getId().equals(item.getParentOrderId())
                    && shop.getLocationId().equals(item.getLocationId()) && pay.getId().equals(item.getPayOrderId())
                    && sameOwner(shop, item) && byId.put(item.getId(), item) == null
                    && item.getQuantity() > 0 && item.getPayAmount() >= 0 && item.getPointsUsed() >= 0);
            quantity = Math.addExact(quantity, item.getQuantity());
            cash = Math.addExact(cash, item.getPayAmount());
            points = Math.addExact(points, item.getPointsUsed());
        }
        require(quantity > 0 && quantity == shop.getQuantity() && cash == shop.getPayAmount()
                && points == shop.getPointsUsed());
        Set<Long> recorded = new HashSet<>();
        for (AfterSaleItem line : lines) {
            Order item = byId.get(line.getItemOrderId());
            require(item != null && line.getQuantity() <= item.getQuantity()
                    && line.getRefundAmount() <= item.getPayAmount() && line.getRefundPoints() <= item.getPointsUsed());
            recorded.add(line.getItemOrderId());
        }
        require(!"IN_PROGRESS".equals(shop.getReverseStatus()) || !recorded.isEmpty());
        var refunded = history.refunded().stream().collect(Collectors.groupingBy(AfterSaleItem::getItemOrderId));
        var pending = history.pending().stream().collect(Collectors.groupingBy(AfterSaleItem::getItemOrderId));
        Map<Long, AfterSaleProgressBO> progress = new HashMap<>();
        int succeeded = 0;
        int occupied = 0;
        int returnedPoints = 0;
        int pendingPoints = 0;
        for (Order item : items) {
            Long id = item.getId();
            require(!"IN_PROGRESS".equals(item.getReverseStatus()) || recorded.contains(id));
            AfterSaleProgressBO row = reconcileItem(item, refunded.getOrDefault(id, List.of()),
                    pending.getOrDefault(id, List.of()));
            progress.put(id, row);
            succeeded = Math.addExact(succeeded, row.getRefundedQuantity());
            occupied = Math.addExact(occupied, row.getPendingQuantity());
            returnedPoints = Math.addExact(returnedPoints, row.getRefundedPoints());
            pendingPoints = Math.addExact(pendingPoints, row.getPendingPoints());
        }
        require(history.refundedFreightAmount() == 0 || succeeded == quantity);
        require(history.pendingFreightAmount() == 0 || succeeded + occupied == quantity
                && history.pending().stream().map(AfterSaleItem::getAfterSaleId).distinct().count() == 1);
        AfterSaleProgressBO total = new AfterSaleProgressBO(succeeded, history.refundedAmount(), returnedPoints,
                occupied, history.pendingAmount(), pendingPoints);
        checkStatus(shop, total);
        return new AfterSaleReviewBO(total, Map.copyOf(progress), history.refundedFreightAmount(),
                history.pendingFreightAmount());
    }

    private static AfterSaleProgressBO reconcileItem(Order item, List<AfterSaleItem> refunded,
                                                     List<AfterSaleItem> pending) {
        int quantity = 0;
        long amount = 0;
        int points = 0;
        for (AfterSaleItem line : refunded) {
            quantity = Math.addExact(quantity, line.getQuantity());
            amount = Math.addExact(amount, line.getRefundAmount());
            points = Math.addExact(points, line.getRefundPoints());
        }
        AfterSaleItem reservation = pending.isEmpty() ? null : pending.getFirst();
        int reserved = reservation == null ? 0 : reservation.getQuantity();
        long reservedAmount = reservation == null ? 0 : reservation.getRefundAmount();
        int reservedPoints = reservation == null ? 0 : reservation.getRefundPoints();
        require(reserved <= item.getQuantity() - quantity && reservedAmount <= item.getPayAmount() - amount
                && reservedPoints <= item.getPointsUsed() - points);
        if (quantity + reserved == item.getQuantity()) {
            require(amount + reservedAmount == item.getPayAmount() && points + reservedPoints == item.getPointsUsed());
        }
        require(item.getRefundedQuantity() != null && item.getRefundedAmount() != null
                && item.getRefundedQuantity() >= 0 && item.getRefundedQuantity() <= quantity
                && item.getRefundedAmount() >= 0 && item.getRefundedAmount() <= amount
                && (item.getRefundedQuantity() != quantity || item.getRefundedAmount() == amount));
        var result = new AfterSaleProgressBO(quantity, amount, points, reserved, reservedAmount, reservedPoints);
        checkStatus(item, result);
        return result;
    }

    private static void checkStatus(Order order, AfterSaleProgressBO progress) {
        String status = order.getReverseStatus();
        require(status != null && KNOWN.contains(status)
                && (!status.equals("REFUNDED") || progress.getRefundedQuantity() == order.getQuantity())
                && (!status.equals("PARTIAL_REFUNDED") || progress.getRefundedQuantity() > 0));
    }

    private static boolean sameOwner(Order shop, Order order) {
        return shop.getMerchantId().equals(order.getMerchantId()) && shop.getCustomerId().equals(order.getCustomerId());
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("订单与售后记录不一致");
        }
    }
}
