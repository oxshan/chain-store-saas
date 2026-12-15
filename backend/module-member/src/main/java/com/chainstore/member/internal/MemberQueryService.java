package com.chainstore.member.internal;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.auth.api.CustomerDirectory;
import com.chainstore.auth.api.CustomerDirectory.CustomerBrief;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.internal.MemberDtos.LedgerCursor;
import com.chainstore.member.internal.MemberDtos.LedgerView;
import com.chainstore.member.internal.MemberDtos.MemberQuery;
import com.chainstore.member.internal.MemberDtos.MemberView;
import com.chainstore.member.internal.MemberDtos.MyLedgerView;
import com.chainstore.member.internal.MemberDtos.MyMemberView;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 会员与积分流水的查询（商户后台、C 端）。都在当前商户上下文里，别的商户的会员一律"不存在"。 */
@Service
public class MemberQueryService {

    private static final Map<String, String> MEMBER_SORT = Map.of(
            "joinedAt", "joined_at", "pointsBalance", "points_balance", "totalPaidAmount", "total_paid_amount",
            "id", "id");
    private static final Map<String, String> LEDGER_SORT = Map.of("createdAt", "created_at", "id", "id");

    private final MemberMapper members;
    private final PointsLedgerMapper ledgers;
    private final CustomerDirectory customers;

    public MemberQueryService(MemberMapper members, PointsLedgerMapper ledgers, CustomerDirectory customers) {
        this.members = members;
        this.ledgers = ledgers;
        this.customers = customers;
    }

    // ---------- 商户后台 ----------

    public PageResult<MemberView> page(MemberQuery query) {
        LambdaQueryWrapper<Member> where = Wrappers.lambdaQuery();
        if (query.getPhone() != null) {
            List<Long> customerIds = customerIdsByPhone(query.getPhone());
            if (customerIds.isEmpty()) {
                return PageResult.empty(query);
            }
            where.in(Member::getCustomerId, customerIds);
        }
        if (query.getJoinedFrom() != null) {
            where.ge(Member::getJoinedAt, query.getJoinedFrom().atStartOfDay());
        }
        if (query.getJoinedTo() != null) {
            where.lt(Member::getJoinedAt, query.getJoinedTo().plusDays(1).atStartOfDay());
        }
        Page<Member> page = members.selectPage(
                query.toPage(MEMBER_SORT, SortOrder.desc("joinedAt"), SortOrder.desc("id")), where);
        Map<Long, CustomerBrief> briefs = customers.findBriefs(
                page.getRecords().stream().map(Member::getCustomerId).toList());
        return PageResult.of(page, m -> view(m, briefs.get(m.getCustomerId())));
    }

    public MemberView get(long memberId) {
        Member member = require(memberId);
        return view(member, customers.findBriefs(List.of(member.getCustomerId())).get(member.getCustomerId()));
    }

    public PageResult<LedgerView> ledger(long memberId, PageQuery query) {
        require(memberId);
        Page<PointsLedger> page = ledgers.selectPage(
                query.toPage(LEDGER_SORT, SortOrder.desc("createdAt"), SortOrder.desc("id")),
                Wrappers.<PointsLedger>lambdaQuery().eq(PointsLedger::getMemberId, memberId));
        return PageResult.of(page, LedgerView::of);
    }

    /** 刚写入的一条流水（手动调整后返回给前端）。 */
    public LedgerView ledgerEntry(long ledgerId) {
        return LedgerView.of(ledgers.selectById(ledgerId));
    }

    // ---------- C 端 ----------

    /** 当前商户里这个顾客的会员；不是会员时为 null（不自动建）。 */
    public MyMemberView myMember(long customerId) {
        Member member = findByCustomer(customerId);
        return member == null ? null : MyMemberView.of(member);
    }

    /** 当前商户里这个顾客的积分明细，按时间倒序；不是会员时为空列表。0 积分的流水（实付不足 1 元的发放记录）不展示。 */
    public CursorPageResult<MyLedgerView> myLedger(long customerId, CursorQuery query) {
        LedgerCursor cursor = CursorCodec.decode(query.getCursor(), LedgerCursor.class);
        Member member = findByCustomer(customerId);
        if (member == null) {
            return new CursorPageResult<>(List.of(), null, false);
        }
        LambdaQueryWrapper<PointsLedger> where = Wrappers.<PointsLedger>lambdaQuery()
                .eq(PointsLedger::getMemberId, member.getId())
                .ne(PointsLedger::getChangePoints, 0)
                .orderByDesc(PointsLedger::getId)
                .last("LIMIT " + (query.getPageSize() + 1));
        if (cursor != null && cursor.id() != null) {
            where.lt(PointsLedger::getId, cursor.id());
        }
        return CursorPageResult.of(ledgers.selectList(where), query.getPageSize(),
                l -> CursorCodec.encode(new LedgerCursor(l.getId())), MyLedgerView::of);
    }

    // ---------- 内部 ----------

    private List<Long> customerIdsByPhone(String phone) {
        if (phone.matches("\\d{11}")) {
            return customers.findIdsByPhone(phone);
        }
        if (phone.matches("\\d{4}")) {
            return customers.findIdsByPhoneSuffix(phone);
        }
        throw new BizException(MemberErrorCode.PHONE_FILTER_INVALID);
    }

    private Member findByCustomer(long customerId) {
        return members.selectOne(Wrappers.<Member>lambdaQuery().eq(Member::getCustomerId, customerId));
    }

    private Member require(long memberId) {
        Member member = members.selectById(memberId);
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        return member;
    }

    private static MemberView view(Member m, CustomerBrief brief) {
        return new MemberView(m.getId(), m.getCustomerId(), brief == null ? null : brief.nickname(),
                brief == null ? null : brief.maskedPhone(), m.getPointsBalance(), m.getTotalPaidAmount(),
                m.getOrderCount(), m.getJoinedAt(), m.getLastOrderAt());
    }
}
