package com.chainstore.member.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.bo.PointsLedgerCursorBO;
import com.chainstore.member.convert.MemberConvert;
import com.chainstore.member.convert.PointsLedgerConvert;
import com.chainstore.member.dto.MallMemberRspDTO;
import com.chainstore.member.dto.MallPointsLedgerRspDTO;
import com.chainstore.member.dto.MemberPageReqDTO;
import com.chainstore.member.dto.MemberRspDTO;
import com.chainstore.member.dto.PointsLedgerRspDTO;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.mapper.PointsLedgerMapper;
import com.chainstore.member.model.Member;
import com.chainstore.member.model.PointsLedger;
import com.chainstore.member.service.MemberService;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class MemberServiceImpl implements MemberService {

    private static final Map<String, String> MEMBER_SORT = Map.of(
            "joinedAt", "joined_at", "pointsBalance", "points_balance", "totalPaidAmount", "total_paid_amount",
            "id", "id");
    private static final Map<String, String> LEDGER_SORT = Map.of("createdAt", "created_at", "id", "id");

    private final MemberMapper members;
    private final PointsLedgerMapper ledgers;
    private final CustomerApi customers;
    private final ShopDirectory shops;

    public MemberServiceImpl(MemberMapper members, PointsLedgerMapper ledgers, CustomerApi customers, ShopDirectory shops) {
        this.members = members;
        this.ledgers = ledgers;
        this.customers = customers;
        this.shops = shops;
    }

    // ---------- 商户后台 ----------

    @Override
    public PageResult<MemberRspDTO> page(MemberPageReqDTO query) {
        List<Long> customerIds = null;
        String phoneLast4 = null;
        if (query.getPhone() != null) {
            String phone = query.getPhone();
            if (phone.matches("\\d{11}")) {
                customerIds = customers.findIdsByPhone(phone);
                if (customerIds.isEmpty()) {
                    return PageResult.empty(query);
                }
            } else if (phone.matches("\\d{4}")) {
                phoneLast4 = phone;
            } else {
                throw new BizException(MemberErrorCode.PHONE_FILTER_INVALID);
            }
        }
        LocalDateTime joinedFrom = query.getJoinedFrom() == null ? null : query.getJoinedFrom().atStartOfDay();
        LocalDateTime joinedBefore = query.getJoinedTo() == null ? null : query.getJoinedTo().plusDays(1).atStartOfDay();
        Page<Member> page = query.toPage(MEMBER_SORT, SortOrder.desc("joinedAt"), SortOrder.desc("id"));
        members.selectMemberPage(page, customerIds, phoneLast4, joinedFrom, joinedBefore);
        Map<Long, CustomerBriefDTO> briefs = customers.findBriefs(page.getRecords().stream().map(Member::getCustomerId).toList());
        return PageResult.of(page, m -> MemberConvert.toRsp(m, briefs.get(m.getCustomerId())));
    }

    @Override
    public MemberRspDTO get(long memberId) {
        Member member = require(memberId);
        return MemberConvert.toRsp(member, customers.findBriefs(List.of(member.getCustomerId())).get(member.getCustomerId()));
    }

    @Override
    public PageResult<PointsLedgerRspDTO> ledger(long memberId, PageQuery query) {
        require(memberId);
        Page<PointsLedger> page = query.toPage(LEDGER_SORT, SortOrder.desc("createdAt"), SortOrder.desc("id"));
        ledgers.selectPageByMember(page, memberId);
        return PageResult.of(page, PointsLedgerConvert::toRsp);
    }

    // ---------- C 端 ----------

    @Override
    public MallMemberRspDTO myMember(String shopCode, long customerId) {
        ShopRef shop = requireShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            Member member = members.selectByCustomerId(customerId);
            return member == null ? null : MemberConvert.toMallRsp(member);
        });
    }

    @Override
    public CursorPageResult<MallPointsLedgerRspDTO> myLedger(String shopCode, long customerId, CursorQuery query) {
        ShopRef shop = requireShop(shopCode);
        PointsLedgerCursorBO cursor = CursorCodec.decode(query.getCursor(), PointsLedgerCursorBO.class);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            Member member = members.selectByCustomerId(customerId);
            if (member == null) {
                return new CursorPageResult<>(List.of(), null, false);
            }
            List<PointsLedger> fetched = ledgers.selectVisibleByMember(member.getId(),
                    cursor == null ? null : cursor.getId(), query.getPageSize() + 1);
            return CursorPageResult.of(fetched, query.getPageSize(),
                    l -> CursorCodec.encode(new PointsLedgerCursorBO(l.getId())), PointsLedgerConvert::toMallRsp);
        });
    }

    // ---------- 内部 ----------

    private Member require(long memberId) {
        Member member = members.selectById(memberId);
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        return member;
    }

    private ShopRef requireShop(String shopCode) {
        ShopRef shop = shops.findByShopCode(shopCode).orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }
}
