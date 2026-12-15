package com.chainstore.member.service.impl;

import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.bo.PointsPostingBO;
import com.chainstore.member.convert.PointsLedgerConvert;
import com.chainstore.member.dto.PointsLedgerRspDTO;
import com.chainstore.member.mapper.PointsLedgerMapper;
import com.chainstore.member.service.PointsLedgerService;
import com.chainstore.member.service.PointsService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsServiceImpl implements PointsService {

    private final PointsLedgerService ledgerService;
    private final PointsLedgerMapper ledgers;
    private final AuditLogger audit;
    private final SnowflakeIdGenerator ids;

    public PointsServiceImpl(PointsLedgerService ledgerService, PointsLedgerMapper ledgers, AuditLogger audit,
            SnowflakeIdGenerator ids) {
        this.ledgerService = ledgerService;
        this.ledgers = ledgers;
        this.audit = audit;
        this.ids = ids;
    }

    @Override
    @Transactional
    public PointsLedgerRspDTO adjust(long memberId, int points, String remark) {
        if (points == 0) {
            throw new BizException(MemberErrorCode.POINTS_ADJUST_ZERO);
        }
        PointsChangeDTO change = ledgerService.post(PointsPostingBO.builder()
                .memberId(memberId)
                .bizType(PointsBizType.ADJUST)
                .bizNo("ADJ" + ids.nextId())
                .points(points)
                .remark(remark)
                .operatorId(LoginUser.current().map(LoginUser::userId).orElse(null))
                .build());
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("points", points);
        detail.put("balanceAfter", change.getBalanceAfter());
        detail.put("remark", remark);
        detail.put("ledgerId", Long.toString(change.getLedgerId()));
        audit.record("POINTS_ADJUST", "MEMBER", memberId, detail);
        return PointsLedgerConvert.toRsp(ledgers.selectById(change.getLedgerId()));
    }
}
