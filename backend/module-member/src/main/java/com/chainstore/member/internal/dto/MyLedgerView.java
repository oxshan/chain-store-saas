package com.chainstore.member.internal.dto;

import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.internal.entity.PointsLedger;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "C 端积分明细")
public record MyLedgerView(
        Long id,
        Integer changePoints,
        Integer balanceAfter,
        PointsBizType bizType,
        @Schema(description = "备注；只有商户手动调整时返回") String remark,
        LocalDateTime createdAt) {

    public static MyLedgerView of(PointsLedger l) {
        return new MyLedgerView(l.getId(), l.getChangePoints(), l.getBalanceAfter(), l.getBizType(),
                l.getBizType() == PointsBizType.ADJUST ? l.getRemark() : null, l.getCreatedAt());
    }
}
