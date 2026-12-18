package com.chainstore.order.service.impl;

import com.chainstore.order.model.AfterSale;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 按累计实退现金比例计算单笔已退款售后的应撤回赠分，保证多次部分退款尾差守恒且无乘法溢出。 */
final class RefundEarnedPointsCalculator {

    private static final Comparator<AfterSale> ORDER = Comparator
            .comparing(AfterSale::getRefundedAt)
            .thenComparing(AfterSale::getId);

    private RefundEarnedPointsCalculator() {
    }

    static int revokePoints(int originalEarned, long payAmount, List<AfterSale> refundedSales, long targetAfterSaleId) {
        if (originalEarned < 0 || payAmount <= 0 || refundedSales == null || refundedSales.isEmpty()) {
            throw new IllegalArgumentException("赠分扣回计算参数无效");
        }
        List<AfterSale> ordered = new ArrayList<>(refundedSales.size());
        Set<Long> seenIds = new HashSet<>(refundedSales.size());
        for (AfterSale sale : refundedSales) {
            if (sale == null || sale.getId() == null || !seenIds.add(sale.getId())
                    || sale.getRefundedAt() == null || sale.getRefundAmount() == null || sale.getRefundAmount() < 0) {
                throw new IllegalArgumentException("已退款售后记录无效");
            }
            ordered.add(sale);
        }
        ordered.sort(ORDER);

        long totalCash = 0;
        long prevCash = -1;
        long cumCash = -1;
        for (AfterSale sale : ordered) {
            long amount = sale.getRefundAmount();
            if (amount > payAmount - totalCash) {
                throw new IllegalArgumentException("累计实退金额超过原实付金额");
            }
            if (sale.getId() == targetAfterSaleId) {
                prevCash = totalCash;
                cumCash = totalCash + amount;
            }
            totalCash += amount;
        }
        if (prevCash < 0) {
            throw new IllegalArgumentException("目标已退款售后单缺失");
        }
        return cumulative(originalEarned, cumCash, payAmount) - cumulative(originalEarned, prevCash, payAmount);
    }

    static int cumulative(int originalEarned, long cash, long payAmount) {
        if (originalEarned < 0 || payAmount <= 0 || cash < 0 || cash > payAmount) {
            throw new IllegalArgumentException("累计比例参数无效");
        }
        if (originalEarned == 0 || cash == 0) {
            return 0;
        }
        if (cash == payAmount) {
            return originalEarned;
        }
        return BigInteger.valueOf(originalEarned)
                .multiply(BigInteger.valueOf(cash))
                .divide(BigInteger.valueOf(payAmount))
                .intValueExact();
    }
}
