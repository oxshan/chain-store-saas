package com.chainstore.member.service.impl;

import com.chainstore.member.api.dto.PointsQuoteDTO;

/** 积分换算的纯计算（不读库），规则见 {@link com.chainstore.member.api.PointsApi}。金额单位分。 */
final class PointsCalculator {

    private PointsCalculator() {
    }

    /**
     * 抵扣试算。
     *
     * @param balance              会员当前余额
     * @param payableAmount        积分抵扣前应付（分），不为负
     * @param requestedPoints      想用的积分，不为负
     * @param pointsPerYuan        多少积分抵 1 元
     * @param pointsMaxDeductRatio 最多抵应付的百分比
     */
    static PointsQuoteDTO quote(int balance, long payableAmount, int requestedPoints, int pointsPerYuan,
            int pointsMaxDeductRatio) {
        int candidate = Math.min(Math.max(balance, 0), requestedPoints);
        if (candidate <= 0 || payableAmount <= 0 || pointsPerYuan <= 0 || pointsMaxDeductRatio <= 0) {
            return new PointsQuoteDTO(0, 0);
        }
        int ratio = Math.min(pointsMaxDeductRatio, 100);
        long amountByPoints = (long) candidate * 100 / pointsPerYuan;
        long maxByRatio = payableAmount <= Long.MAX_VALUE / 100 ? payableAmount * ratio / 100 : payableAmount / 100 * ratio;
        long deductAmount = Math.min(amountByPoints, maxByRatio);
        // 换算出这笔抵扣金额所需的最少积分：ceil(deductAmount × pointsPerYuan / 100)，不会超过 candidate
        int usablePoints = (int) ((deductAmount * pointsPerYuan + 99) / 100);
        return new PointsQuoteDTO(usablePoints, deductAmount);
    }

    /** 支付发放的积分：floor(payAmount × pointsEarnPerYuan / 100)，超过 int 上限按上限。 */
    static int earnedPoints(long payAmount, int pointsEarnPerYuan) {
        if (payAmount <= 0 || pointsEarnPerYuan <= 0) {
            return 0;
        }
        if (payAmount / 100 > Integer.MAX_VALUE / pointsEarnPerYuan) {
            return Integer.MAX_VALUE;
        }
        // 这里 payAmount × pointsEarnPerYuan 不超过约 2^31 × 100，不会溢出
        return (int) Math.min(payAmount * pointsEarnPerYuan / 100, Integer.MAX_VALUE);
    }
}
