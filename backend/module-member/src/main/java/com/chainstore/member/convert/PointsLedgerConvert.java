package com.chainstore.member.convert;

import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.dto.MallPointsLedgerRspDTO;
import com.chainstore.member.dto.PointsLedgerRspDTO;
import com.chainstore.member.model.PointsLedger;

/** 积分流水 model → DTO。 */
public final class PointsLedgerConvert {

    private PointsLedgerConvert() {
    }

    public static PointsLedgerRspDTO toRsp(PointsLedger l) {
        PointsLedgerRspDTO dto = new PointsLedgerRspDTO();
        dto.setId(l.getId());
        dto.setMemberId(l.getMemberId());
        dto.setChangePoints(l.getChangePoints());
        dto.setBalanceAfter(l.getBalanceAfter());
        dto.setBizType(l.getBizType());
        dto.setBizNo(l.getBizNo());
        dto.setRemark(l.getRemark());
        dto.setOperatorId(l.getOperatorId());
        dto.setCreatedAt(l.getCreatedAt());
        return dto;
    }

    /** C 端只展示商户手动调整的备注，不返回业务单号。 */
    public static MallPointsLedgerRspDTO toMallRsp(PointsLedger l) {
        MallPointsLedgerRspDTO dto = new MallPointsLedgerRspDTO();
        dto.setId(l.getId());
        dto.setChangePoints(l.getChangePoints());
        dto.setBalanceAfter(l.getBalanceAfter());
        dto.setBizType(l.getBizType());
        dto.setRemark(l.getBizType() == PointsBizType.ADJUST ? l.getRemark() : null);
        dto.setCreatedAt(l.getCreatedAt());
        return dto;
    }

    /** @param duplicate 这笔流水是不是之前已经记过的 */
    public static PointsChangeDTO toChange(PointsLedger l, boolean duplicate) {
        return new PointsChangeDTO(l.getId(), l.getMemberId(), l.getBizType(), l.getChangePoints(), l.getBalanceAfter(),
                duplicate);
    }
}
