package com.chainstore.order.service.impl;

import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

record AfterSaleHistory(long refundedAmount, long pendingAmount, long refundedFreightAmount,
                        long pendingFreightAmount, List<AfterSaleItem> refunded, List<AfterSaleItem> pending) {

    static AfterSaleHistory from(Order shop, List<AfterSale> sales, List<AfterSaleItem> items) {
        if (shop.getLevel() != OrderLevel.SHOP || shop.getFreightAmount() == null || shop.getFreightAmount() < 0) {
            throw new IllegalArgumentException("店铺订单或原运费无效");
        }
        var bySale = items.stream().collect(Collectors.groupingBy(AfterSaleItem::getAfterSaleId));
        List<AfterSaleItem> refunded = new ArrayList<>();
        List<AfterSaleItem> pending = new ArrayList<>();
        Set<Long> occupied = new HashSet<>();
        long refundedAmount = 0;
        long pendingAmount = 0;
        long refundedFreight = 0;
        long pendingFreight = 0;
        for (AfterSale sale : sales) {
            if (!shop.getId().equals(sale.getShopOrderId()) || !shop.getLocationId().equals(sale.getLocationId())
                    || !Objects.equals(shop.getMerchantId(), sale.getMerchantId()) || sale.getStatus() == null) {
                throw new IllegalArgumentException("售后单归属或状态无效");
            }
            List<AfterSaleItem> lines = bySale.remove(sale.getId());
            long freight = checkTotals(sale, lines, shop.getFreightAmount());
            switch (sale.getStatus()) {
                case REJECTED, CANCELLED -> {
                    continue;
                }
                case REFUNDED -> {
                    refundedAmount = Math.addExact(refundedAmount, sale.getRefundAmount());
                    refundedFreight = Math.addExact(refundedFreight, freight);
                    refunded.addAll(lines);
                }
                case PENDING_REVIEW, PENDING_RETURN, PENDING_RECEIVE, REFUNDING -> {
                    for (AfterSaleItem line : lines) {
                        if (!occupied.add(line.getItemOrderId())) {
                            throw new IllegalArgumentException("商品存在多张进行中的售后单");
                        }
                    }
                    pendingAmount = Math.addExact(pendingAmount, sale.getRefundAmount());
                    pendingFreight = Math.addExact(pendingFreight, freight);
                    pending.addAll(lines);
                }
                default -> throw new IllegalArgumentException("无法识别售后状态");
            }
        }
        if (!bySale.isEmpty() || pendingFreight > shop.getFreightAmount() - refundedFreight
                || pendingAmount > shop.getPayAmount() - refundedAmount) {
            throw new IllegalArgumentException("售后明细归属或店铺退款总额异常");
        }
        return new AfterSaleHistory(refundedAmount, pendingAmount, refundedFreight, pendingFreight,
                List.copyOf(refunded), List.copyOf(pending));
    }

    private static long checkTotals(AfterSale sale, List<AfterSaleItem> lines, long originalFreight) {
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("售后单缺少商品明细");
        }
        Set<Long> itemIds = new HashSet<>();
        long cash = 0;
        int points = 0;
        for (AfterSaleItem line : lines) {
            if (!Objects.equals(line.getMerchantId(), sale.getMerchantId()) || !itemIds.add(line.getItemOrderId())
                    || line.getQuantity() <= 0 || line.getRefundAmount() < 0 || line.getRefundPoints() < 0) {
                throw new IllegalArgumentException("售后商品明细无效");
            }
            cash = Math.addExact(cash, line.getRefundAmount());
            points = Math.addExact(points, line.getRefundPoints());
        }
        long freight = Math.subtractExact(sale.getRefundAmount(), cash);
        if (points != sale.getRefundPoints() || freight != 0 && freight != originalFreight) {
            throw new IllegalArgumentException("售后单积分或运费与明细不符");
        }
        return freight;
    }
}
