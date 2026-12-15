package com.chainstore.member.internal.dto;

import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.internal.entity.PointsLedger;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "积分流水")
public record LedgerView(
        Long id,
        Long memberId,
        @Schema(description = "变动积分，增加为正、减少为负") Integer changePoints,
        Integer balanceAfter,
        PointsBizType bizType,
        String bizNo,
        String remark,
        @Schema(description = "操作员工 ID；系统记账为 null") Long operatorId,
        LocalDateTime createdAt) {

    public static LedgerView of(PointsLedger l) {
        return new LedgerView(l.getId(), l.getMemberId(), l.getChangePoints(), l.getBalanceAfter(), l.getBizType(),
                l.getBizNo(), l.getRemark(), l.getOperatorId(), l.getCreatedAt());
    }
}
