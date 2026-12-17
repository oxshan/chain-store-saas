package com.chainstore.member.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.bo.PointsPostingBO;
import com.chainstore.member.convert.PointsLedgerConvert;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.mapper.PointsLedgerMapper;
import com.chainstore.member.model.Member;
import com.chainstore.member.model.PointsLedger;
import com.chainstore.member.service.PointsLedgerService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.OptionalInt;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 积分记账。每次记账：锁会员行（SELECT ... FOR UPDATE，同一会员的记账串行）→ 计算变动 → 写流水（唯一索引
 * uk_merchant_biz 保证同一 bizNo 只记一次）→ 按版本号更新会员余额。流水的 balance_after 与会员余额在同一事务里写入，始终一致；
 * 余额另有数据库 CHECK 约束兜底，不会为负。
 */
@Service
public class PointsLedgerServiceImpl implements PointsLedgerService {

    static final int BIZ_NO_MAX_LENGTH = 64;

    private final MemberMapper members;
    private final PointsLedgerMapper ledgers;
    private final Clock clock;

    public PointsLedgerServiceImpl(MemberMapper members, PointsLedgerMapper ledgers, Clock clock) {
        this.members = members;
        this.ledgers = ledgers;
        this.clock = clock;
    }

    private static void requireBizNo(String bizNo) {
        if (bizNo == null || bizNo.isBlank() || bizNo.length() > BIZ_NO_MAX_LENGTH) {
            throw new BizException(MemberErrorCode.BIZ_NO_REQUIRED);
        }
    }

    @Override
    public OptionalInt findOriginalEarnedPoints(long memberId, String bizNo) {
        requireBizNo(bizNo);
        if (members.selectById(memberId) == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        PointsLedger ledger = ledgers.selectByBiz(PointsBizType.EARN, bizNo);
        if (ledger == null) {
            return OptionalInt.empty();
        }
        // 数据库排序规则可能匹配大小写不同的单号，返回积分前严格核对原始业务键。
        Integer points = ledger.getChangePoints();
        if (!Long.valueOf(memberId).equals(ledger.getMemberId()) || ledger.getBizType() != PointsBizType.EARN
                || !bizNo.equals(ledger.getBizNo()) || points == null || points < 0
                || ledger.getBalanceAfter() == null || ledger.getBalanceAfter() < points) {
            throw new BizException(MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        }
        return OptionalInt.of(points);
    }

    @Override
    @Transactional
    public PointsChangeDTO post(PointsPostingBO posting) {
        String bizNo = posting.getBizNo();
        requireBizNo(bizNo);
        Member member = members.selectByIdForUpdate(posting.getMemberId());
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        // 快速判重。调用方事务里的普通读可能是旧快照、看不到刚提交的流水，所以最终以插入时的唯一索引为准
        PointsLedger existing = ledgers.selectByBiz(posting.getBizType(), bizNo);
        if (existing != null) {
            return duplicate(existing, posting.getMemberId());
        }
        int change;
        String remark;
        try {
            change = changeOf(posting, member);
            remark = remarkOf(posting, member, change);
        } catch (BizException e) {
            // 例如余额不足：可能是第一次已经扣过了，当前读再确认一次（这一行存在时只锁这一行）
            PointsLedger committed = ledgers.selectByBizForShare(posting.getBizType(), bizNo);
            if (committed != null) {
                return duplicate(committed, posting.getMemberId());
            }
            throw e;
        }
        int balanceAfter = Math.addExact(member.getPointsBalance(), change);

        PointsLedger ledger = new PointsLedger();
        ledger.setMemberId(posting.getMemberId());
        ledger.setChangePoints(change);
        ledger.setBalanceAfter(balanceAfter);
        ledger.setBizType(posting.getBizType());
        ledger.setBizNo(bizNo);
        ledger.setRemark(remark);
        ledger.setOperatorId(posting.getOperatorId());
        try {
            ledgers.insert(ledger);
        } catch (DuplicateKeyException e) {
            PointsLedger committed = ledgers.selectByBizForShare(posting.getBizType(), bizNo);
            if (committed == null) {
                throw e;
            }
            return duplicate(committed, posting.getMemberId());
        }

        member.setPointsBalance(balanceAfter);
        if (posting.getBizType() == PointsBizType.EARN) {
            member.setTotalPaidAmount(member.getTotalPaidAmount() + posting.getPayAmount());
            member.setOrderCount(member.getOrderCount() + 1);
            member.setLastOrderAt(LocalDateTime.now(clock));
        }
        if (members.updateById(member) != 1) {
            // 持有行锁时版本号不会变；走到这里说明有绕过行锁的写入
            throw new IllegalStateException("会员积分更新失败（版本冲突）: member=" + posting.getMemberId());
        }
        return PointsLedgerConvert.toChange(ledger, false);
    }

    /** 按业务类型算出实际变动的积分。 */
    private static int changeOf(PointsPostingBO posting, Member member) {
        int balance = member.getPointsBalance();
        int points = posting.getPoints();
        return switch (posting.getBizType()) {
            case USE -> {
                if (balance < points) {
                    throw new BizException(MemberErrorCode.POINTS_INSUFFICIENT, balance);
                }
                yield -points;
            }
            case USE_RETURN, EARN -> points;
            case EARN_REVOKE -> -Math.min(points, balance);
            case ADJUST -> {
                if (points < 0 && balance < -points) {
                    throw new BizException(MemberErrorCode.POINTS_INSUFFICIENT, balance);
                }
                yield points;
            }
        };
    }

    private static String remarkOf(PointsPostingBO posting, Member member, int change) {
        if (posting.getBizType() == PointsBizType.EARN_REVOKE && -change < posting.getPoints()) {
            return "应撤回 %d 积分，余额不足，差额 %d 积分未扣回".formatted(posting.getPoints(), posting.getPoints() + change);
        }
        return posting.getRemark();
    }

    private static PointsChangeDTO duplicate(PointsLedger existing, long memberId) {
        if (existing.getMemberId() != memberId) {
            throw new BizException(MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        }
        return PointsLedgerConvert.toChange(existing, true);
    }
}
