package com.chainstore.order.service.impl;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RefundAllocationCalculator {

    private RefundAllocationCalculator() {
    }

    static RefundAllocation calculate(RefundShop snapshot, RefundLimit payment, List<RefundRequestLine> request) {
        if (snapshot == null || payment == null || !snapshot.payOrderId().equals(payment.orderId())
                || request == null || request.isEmpty()) {
            throw new IllegalArgumentException("退款申请或支付单无效");
        }
        Map<Long, RefundItem> items = indexItems(snapshot);
        Map<Long, RefundShare> shares = new HashMap<>();
        long amount = 0;
        for (RefundRequestLine line : request) {
            if (line == null || !items.containsKey(line.itemOrderId()) || line.quantity() == null
                    || shares.containsKey(line.itemOrderId())) {
                throw new IllegalArgumentException("申请商品行无效或重复");
            }
            RefundShare share = items.get(line.itemOrderId()).allocate(line.quantity());
            shares.put(line.itemOrderId(), share);
            amount = Math.addExact(amount, share.payAmount());
        }
        long freight = freight(snapshot, shares);
        long total = Math.addExact(amount, freight);
        snapshot.shop().check(total);
        payment.check(total);
        return new RefundAllocation(shares, freight, total);
    }

    private static Map<Long, RefundItem> indexItems(RefundShop snapshot) {
        RefundLimit shop = snapshot.shop();
        int quantity = snapshot.quantity();
        long paid = shop.payAmount() - snapshot.freightAmount();
        long refunded = shop.refundedAmount() - snapshot.refundedFreightAmount();
        long pending = shop.pendingAmount() - snapshot.pendingFreightAmount();
        Map<Long, RefundItem> items = new HashMap<>();
        for (RefundItem item : snapshot.items()) {
            if (!shop.orderId().equals(item.shopOrderId()) || items.put(item.itemOrderId(), item) != null
                    || item.original().quantity() > quantity || item.original().payAmount() > paid
                    || item.refunded().payAmount() > refunded || item.pending().payAmount() > pending) {
                throw new IllegalArgumentException("商品行与店铺退款快照不一致");
            }
            quantity -= item.original().quantity();
            paid -= item.original().payAmount();
            refunded -= item.refunded().payAmount();
            pending -= item.pending().payAmount();
        }
        if (quantity != 0 || paid != 0 || refunded != 0 || pending != 0) {
            throw new IllegalArgumentException("店铺商品数量或金额不守恒");
        }
        return items;
    }

    private static long freight(RefundShop snapshot, Map<Long, RefundShare> shares) {
        if (snapshot.refundedFreightAmount() != 0 || snapshot.pendingFreightAmount() != 0) {
            return 0;
        }
        for (RefundItem item : snapshot.items()) {
            RefundShare share = shares.get(item.itemOrderId());
            int requested = share == null ? 0 : share.quantity();
            if (item.original().quantity() - item.refunded().quantity() != requested) {
                return 0;
            }
        }
        return snapshot.freightAmount();
    }
}
