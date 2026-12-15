package com.chainstore.member.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 积分记账。每次记账：锁会员行（SELECT ... FOR UPDATE，同一会员的记账串行）→ 计算变动 → 写流水（唯一索引
 * uk_merchant_biz 保证同一 bizNo 只记一次）→ 按版本号更新会员余额。流水的 balance_after 与会员余额在同一事务里写入，始终一致；
 * 余额另有数据库 CHECK 约束兜底，不会为负。
 */
@Service
public class PointsService implements PointsApi {

    static final int BIZ_NO_MAX_LENGTH = 64;

    private final MemberMapper members;
    private final PointsLedgerMapper ledgers;
    private final MerchantSettingApi settings;
    private final AuditLogger audit;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;

    public PointsService(MemberMapper members, PointsLedgerMapper ledgers, MerchantSettingApi settings,
            AuditLogger audit, SnowflakeIdGenerator ids, Clock clock) {
        this.members = members;
        this.ledgers = ledgers;
        this.settings = settings;
        this.audit = audit;
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public PointsQuote quoteDeduction(long memberId, long payableAmountBeforePoints, int requestedPoints) {
        if (payableAmountBeforePoints < 0) {
            throw new BizException(MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        }
        if (requestedPoints < 0) {
            throw new BizException(MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        }
        Member member = members.selectById(memberId);
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        MerchantSettings rules = settings.current();
        return PointsCalculator.quote(member.getPointsBalance(), payableAmountBeforePoints, requestedPoints,
                rules.pointsPerYuan(), rules.pointsMaxDeductRatio());
    }

    @Override
    @Transactional
    public PointsChange use(long memberId, int points, String bizNo) {
        requirePositive(points);
        return post(memberId, PointsBizType.USE, bizNo, null, m -> {
            if (m.getPointsBalance() < points) {
                throw new BizException(MemberErrorCode.POINTS_INSUFFICIENT, m.getPointsBalance());
            }
            return new Entry(-points, null);
        });
    }

    @Override
    @Transactional
    public PointsChange returnUsed(long memberId, int points, String bizNo) {
        requirePositive(points);
        return post(memberId, PointsBizType.USE_RETURN, bizNo, null, m -> new Entry(points, null));
    }

    @Override
    @Transactional
    public PointsChange earn(long memberId, long payAmount, String bizNo) {
        if (payAmount < 0) {
            throw new BizException(MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        }
        requireBizNo(bizNo);
        int points = PointsCalculator.earnedPoints(payAmount, settings.current().pointsEarnPerYuan());
        return post(memberId, PointsBizType.EARN, bizNo, null, m -> {
            m.setTotalPaidAmount(m.getTotalPaidAmount() + payAmount);
            m.setOrderCount(m.getOrderCount() + 1);
            m.setLastOrderAt(LocalDateTime.now(clock));
            return new Entry(points, null);
        });
    }

    @Override
    @Transactional
    public PointsChange revokeEarned(long memberId, int points, String bizNo) {
        requirePositive(points);
        return post(memberId, PointsBizType.EARN_REVOKE, bizNo, null, m -> {
            int deducted = Math.min(points, m.getPointsBalance());
            String remark = deducted < points
                    ? "应撤回 %d 积分，余额不足，差额 %d 积分未扣回".formatted(points, points - deducted)
                    : null;
            return new Entry(-deducted, remark);
        });
    }

    /**
     * 商户手动调整（ADJUST）：可正可负，扣减不能超过余额。流水 bizNo 由服务端生成，操作人记在流水和审计日志里。
     */
    @Transactional
    public PointsChange adjust(long memberId, int points, String remark) {
        if (points == 0) {
            throw new BizException(MemberErrorCode.POINTS_ADJUST_ZERO);
        }
        Long operatorId = LoginUser.current().map(LoginUser::userId).orElse(null);
        PointsChange change = post(memberId, PointsBizType.ADJUST, "ADJ" + ids.nextId(), operatorId, m -> {
            if (points < 0 && m.getPointsBalance() < -points) {
                throw new BizException(MemberErrorCode.POINTS_INSUFFICIENT, m.getPointsBalance());
            }
            return new Entry(points, remark);
        });
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("points", points);
        detail.put("balanceAfter", change.balanceAfter());
        detail.put("remark", remark);
        detail.put("ledgerId", Long.toString(change.ledgerId()));
        audit.record("POINTS_ADJUST", "MEMBER", memberId, detail);
        return change;
    }

    // ---------- 记账 ----------

    /** 一笔记账的内容：变动积分和流水备注；计算时可以顺带修改会员的其他字段（累计实付等）。 */
    private record Entry(int changePoints, String remark) {
    }

    @FunctionalInterface
    private interface Posting {
        Entry apply(Member lockedMember);
    }

    private PointsChange post(long memberId, PointsBizType type, String bizNo, Long operatorId, Posting posting) {
        requireBizNo(bizNo);
        Member member = members.selectOne(Wrappers.<Member>lambdaQuery().eq(Member::getId, memberId).last("FOR UPDATE"));
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        // 快速判重。调用方事务里的普通读可能是旧快照、看不到刚提交的流水，所以最终以插入时的唯一索引为准
        PointsLedger existing = findLedger(type, bizNo, false);
        if (existing != null) {
            return duplicate(existing, memberId);
        }
        Entry entry;
        try {
            entry = posting.apply(member);
        } catch (BizException e) {
            // 例如余额不足：可能是第一次已经扣过了，当前读再确认一次（这一行存在时只锁这一行）
            PointsLedger committed = findLedger(type, bizNo, true);
            if (committed != null) {
                return duplicate(committed, memberId);
            }
            throw e;
        }
        int balanceAfter = Math.addExact(member.getPointsBalance(), entry.changePoints());

        PointsLedger ledger = new PointsLedger();
        ledger.setMemberId(memberId);
        ledger.setChangePoints(entry.changePoints());
        ledger.setBalanceAfter(balanceAfter);
        ledger.setBizType(type);
        ledger.setBizNo(bizNo);
        ledger.setRemark(entry.remark());
        ledger.setOperatorId(operatorId);
        try {
            ledgers.insert(ledger);
        } catch (DuplicateKeyException e) {
            PointsLedger committed = findLedger(type, bizNo, true);
            if (committed == null) {
                throw e;
            }
            return duplicate(committed, memberId);
        }

        member.setPointsBalance(balanceAfter);
        if (members.updateById(member) != 1) {
            // 持有行锁时版本号不会变；走到这里说明有绕过行锁的写入
            throw new IllegalStateException("会员积分更新失败（版本冲突）: member=" + memberId);
        }
        return new PointsChange(ledger.getId(), memberId, type, entry.changePoints(), balanceAfter, false);
    }

    private PointsLedger findLedger(PointsBizType type, String bizNo, boolean currentRead) {
        var query = Wrappers.<PointsLedger>lambdaQuery()
                .eq(PointsLedger::getBizType, type)
                .eq(PointsLedger::getBizNo, bizNo);
        if (currentRead) {
            query.last("FOR SHARE");
        }
        return ledgers.selectOne(query);
    }

    private static PointsChange duplicate(PointsLedger existing, long memberId) {
        if (existing.getMemberId() != memberId) {
            throw new BizException(MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        }
        return new PointsChange(existing.getId(), memberId, existing.getBizType(), existing.getChangePoints(),
                existing.getBalanceAfter(), true);
    }

    private static void requirePositive(int points) {
        if (points <= 0) {
            throw new BizException(MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        }
    }

    private static void requireBizNo(String bizNo) {
        if (bizNo == null || bizNo.isBlank() || bizNo.length() > BIZ_NO_MAX_LENGTH) {
            throw new BizException(MemberErrorCode.BIZ_NO_REQUIRED);
        }
    }
}
