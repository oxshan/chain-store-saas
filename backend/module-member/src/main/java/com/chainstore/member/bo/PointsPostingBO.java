package com.chainstore.member.bo;

import com.chainstore.member.api.PointsBizType;
import lombok.Builder;
import lombok.Data;

/**
 * 一笔积分记账请求。不同业务类型的规则见 {@link com.chainstore.member.service.PointsLedgerService#post}。
 */
@Data
@Builder
public class PointsPostingBO {

    private long memberId;
    private PointsBizType bizType;
    private String bizNo;
    /**
     * 积分数：USE / USE_RETURN / EARN_REVOKE 为要扣减或退回的数量（正数）；EARN 为已按规则算好的发放量（可为 0）；
     * ADJUST 为带符号的调整量。
     */
    private int points;
    /** EARN：本次实付（分），累加到会员的累计实付 */
    private long payAmount;
    /** 流水备注（ADJUST 必填） */
    private String remark;
    /** 操作员工 ID；系统记账为 null */
    private Long operatorId;
}
