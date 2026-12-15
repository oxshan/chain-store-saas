package com.chainstore.member.api.dto;

import com.chainstore.member.api.PointsBizType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 一次积分记账的结果（{@link com.chainstore.member.api.PointsApi} 的记账方法）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PointsChangeDTO {

    /** 流水 ID */
    private long ledgerId;

    /** 会员 ID */
    private long memberId;

    /** 业务类型 */
    private PointsBizType bizType;

    /** 实际变动的积分（增加为正、减少为负） */
    private int changePoints;

    /** 记账后的余额 */
    private int balanceAfter;

    /** true = 这个 bizNo 之前已经记过账，本次没有再记 */
    private boolean duplicate;
}
