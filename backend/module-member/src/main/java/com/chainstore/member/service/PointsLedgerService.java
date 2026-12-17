package com.chainstore.member.service;

import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.bo.PointsPostingBO;
import java.util.OptionalInt;

/** 积分记账（写流水 + 更新会员余额），PointsApi 和商户手动调整共用。 */
public interface PointsLedgerService {

    /** 按原会员和发放业务单号查 EARN，保留 0 积分记录。 */
    OptionalInt findOriginalEarnedPoints(long memberId, String bizNo);

    /**
     * 记一笔账，按 (商户, 业务类型, bizNo) 幂等。各业务类型的规则：
     * <ul>
     *   <li>USE：扣 {@code points}，余额不足抛 {@code 192001}</li>
     *   <li>USE_RETURN：加 {@code points}</li>
     *   <li>EARN：加 {@code points}（可为 0），并累加累计实付、订单数，更新最近下单时间</li>
     *   <li>EARN_REVOKE：扣 {@code points}，余额不足时扣到 0，差额记在 remark</li>
     *   <li>ADJUST：加带符号的 {@code points}，扣减超过余额抛 {@code 192001}</li>
     * </ul>
     *
     * @throws com.chainstore.common.error.BizException {@code 193001} 会员不存在；{@code 193002} bizNo 已用于别的会员；
     *                                                  {@code 190005} bizNo 为空或超长
     */
    PointsChangeDTO post(PointsPostingBO posting);
}
