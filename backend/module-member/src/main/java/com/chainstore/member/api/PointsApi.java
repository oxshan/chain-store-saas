package com.chainstore.member.api;

/**
 * 积分记账与抵扣试算（data-model M8），供下单、支付、取消、退款使用。
 *
 * <p>约定：
 * <ul>
 *   <li>都在当前商户上下文里执行；别的商户的会员一律是"不存在"（{@link MemberErrorCode#MEMBER_NOT_FOUND}）。</li>
 *   <li>记账方法在调用方事务里执行（没有事务时自己开一个），和订单等业务数据一起提交或回滚。</li>
 *   <li>记账按 (商户, 业务类型, bizNo) 幂等：同一 bizNo 重复调用只记一次账，之后的调用直接返回第一次的结果
 *       （{@link PointsChange#duplicate()} 为 true），不比较本次传入的数量；同一 bizNo 已用于别的会员时抛
 *       {@link MemberErrorCode#POINTS_BIZ_NO_CONFLICT}。</li>
 *   <li>余额更新在会员行锁内完成，流水的 {@code balanceAfter} 与会员余额一致，余额永远不为负。</li>
 * </ul>
 * bizNo 最长 64 个字符，建议用订单号 / 退款单号。
 */
public interface PointsApi {

    /**
     * 抵扣试算（不记账）：按商户的 {@code pointsPerYuan} 换算，抵扣金额不超过 {@code pointsMaxDeductRatio}% 的应付金额，
     * 使用的积分不超过余额和 {@code requestedPoints}，金额向下取整到分；{@code usablePoints} 是换算出这笔抵扣金额所需的最少积分。
     *
     * @param payableAmountBeforePoints 积分抵扣前的应付金额（分）
     * @param requestedPoints           想用多少积分；传 {@link Integer#MAX_VALUE} 表示能用多少用多少；0 返回 (0, 0)
     * @throws com.chainstore.common.error.BizException {@code 193001} 会员不存在；{@code 190002} 金额为负；{@code 190001} 积分为负
     */
    PointsQuote quoteDeduction(long memberId, long payableAmountBeforePoints, int requestedPoints);

    /**
     * 下单抵扣（USE）。
     *
     * @param points 扣减的积分，大于 0
     * @throws com.chainstore.common.error.BizException {@code 192001} 余额不足；{@code 193001} 会员不存在
     */
    PointsChange use(long memberId, int points, String bizNo);

    /** 取消 / 退款退回抵扣的积分（USE_RETURN）。{@code points} 大于 0。 */
    PointsChange returnUsed(long memberId, int points, String bizNo);

    /**
     * 支付成功发放积分（EARN）：{@code payAmount × pointsEarnPerYuan / 100} 向下取整。
     * 同时累加会员的累计实付、订单数并更新最近下单时间（与流水同一幂等键）。实付不足以得 1 分时也记一条 0 积分的流水作为幂等记录。
     *
     * @param payAmount 实付金额（分），不能为负
     */
    PointsChange earn(long memberId, long payAmount, String bizNo);

    /**
     * 退款撤回已发放的积分（EARN_REVOKE）。余额不足时扣到 0，差额记在流水 remark 里（{@link PointsChange#changePoints()} 是实际扣减量）。
     *
     * @param points 要撤回的积分，大于 0
     */
    PointsChange revokeEarned(long memberId, int points, String bizNo);

    /**
     * 抵扣试算结果。
     *
     * @param usablePoints 实际会用掉的积分
     * @param deductAmount 抵扣金额（分）
     */
    record PointsQuote(int usablePoints, long deductAmount) {
    }

    /**
     * 一次记账的结果。
     *
     * @param ledgerId     流水 ID
     * @param memberId     会员 ID
     * @param bizType      业务类型
     * @param changePoints 实际变动的积分（增加为正、减少为负）
     * @param balanceAfter 记账后的余额
     * @param duplicate    true = 这个 bizNo 之前已经记过账，本次没有再记
     */
    record PointsChange(long ledgerId, long memberId, PointsBizType bizType, int changePoints, int balanceAfter,
            boolean duplicate) {
    }
}
