package com.chainstore.member.api;

import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import java.util.OptionalInt;

/**
 * 积分记账与抵扣试算（data-model M8），供下单、支付、取消、退款使用。
 *
 * <p>约定：
 * <ul>
 *   <li>都在当前商户上下文里执行；别的商户的会员一律是"不存在"（{@link MemberErrorCode#MEMBER_NOT_FOUND}）。</li>
 *   <li>记账方法在调用方事务里执行（没有事务时自己开一个），和订单等业务数据一起提交或回滚。</li>
 *   <li>记账按 (商户, 业务类型, bizNo) 幂等：同一 bizNo 重复调用只记一次账，之后的调用直接返回第一次的结果
 *       （{@link PointsChangeDTO#isDuplicate()} 为 true），不比较本次传入的数量；同一 bizNo 已用于别的会员时抛
 *       {@link MemberErrorCode#POINTS_BIZ_NO_CONFLICT}。</li>
 *   <li>余额更新在会员行锁内完成，流水的 {@code balanceAfter} 与会员余额一致，余额永远不为负。</li>
 * </ul>
 * bizNo 最长 64 个字符，建议用订单号 / 退款单号。
 */
public interface PointsApi {

    /**
     * 只读抵扣试算，不加行锁、不记账、不补建商户设置。缺少配置行时使用默认积分规则。
     * 按商户的 {@code pointsPerYuan} 换算，抵扣金额不超过 {@code pointsMaxDeductRatio}% 的应付金额，
     * 使用的积分不超过余额和 {@code requestedPoints}，金额向下取整到分；{@code usablePoints} 是换算出这笔抵扣金额所需的最少积分。
     *
     * @param payableAmountBeforePoints 积分抵扣前的应付金额（分）
     * @param requestedPoints           想用多少积分；传 {@link Integer#MAX_VALUE} 表示能用多少用多少；0 返回 (0, 0)
     * @throws com.chainstore.common.error.BizException {@code 193001} 会员不存在；{@code 190002} 金额为负；{@code 190001} 积分为负
     */
    PointsQuoteDTO quoteDeduction(long memberId, long payableAmountBeforePoints, int requestedPoints);

    /**
     * 下单抵扣（USE）。
     *
     * @param points 扣减的积分，大于 0
     * @throws com.chainstore.common.error.BizException {@code 192001} 余额不足；{@code 193001} 会员不存在
     */
    PointsChangeDTO use(long memberId, int points, String bizNo);

    /** 取消 / 退款退回抵扣的积分（USE_RETURN）。{@code points} 大于 0。 */
    PointsChangeDTO returnUsed(long memberId, int points, String bizNo);

    /**
     * 支付成功发放积分（EARN）：{@code payAmount × pointsEarnPerYuan / 100} 向下取整。
     * 同时累加会员的累计实付、订单数并更新最近下单时间（与流水同一幂等键）。实付不足以得 1 分时也记一条 0 积分的流水作为幂等记录。
     *
     * @param payAmount 实付金额（分），不能为负
     */
    PointsChangeDTO earn(long memberId, long payAmount, String bizNo);

    /**
     * 按原发放业务单号普通读当前商户的 EARN 流水。返回原始发放积分（含 0），不扣除后续撤回量。
     * 空结果表示当前事务快照中没有该发放记录。
     *
     * @throws com.chainstore.common.error.BizException {@code 190005} 单号无效；{@code 193001} 会员不存在；
     *         {@code 193002} 流水归属、业务键或积分数据异常
     */
    OptionalInt findOriginalEarnedPoints(long memberId, String bizNo);

    /**
     * 退款撤回已发放的积分（EARN_REVOKE）。余额不足时扣到 0，差额记在流水 remark 里（{@link PointsChangeDTO#getChangePoints()} 是实际扣减量）。
     *
     * @param points 要撤回的积分，大于 0
     */
    PointsChangeDTO revokeEarned(long memberId, int points, String bizNo);

}
