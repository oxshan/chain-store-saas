package com.chainstore.member.service.impl;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.model.Member;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 按当前商户和顾客查询会员或幂等入会。 */
@Service
public class MemberApiImpl implements MemberApi {

    private final MemberMapper members;
    private final CustomerApi customers;
    private final Clock clock;

    public MemberApiImpl(MemberMapper members, CustomerApi customers, Clock clock) {
        this.members = members;
        this.customers = customers;
        this.clock = clock;
    }

    @Override
    public Optional<Long> findMemberId(long customerId) {
        MerchantContext.require();
        Member member = members.selectByCustomerId(customerId);
        return member == null ? Optional.empty() : Optional.of(member.getId());
    }

    /**
     * 先查后插，并发插入由唯一索引 uk_merchant_customer 兜底：输的一方捕获 {@link DuplicateKeyException}，
     * 再用当前读（FOR SHARE）取胜出方已提交的行（在调用方事务里普通读可能读到旧快照）。
     */
    @Override
    @Transactional
    public long ensureMember(long customerId) {
        MerchantContext.require();
        Member existing = members.selectByCustomerId(customerId);
        if (existing != null) {
            return existing.getId();
        }
        Member member = new Member();
        member.setCustomerId(customerId);
        member.setPhoneLast4(resolvePhoneLast4(customerId));
        member.setPointsBalance(0);
        member.setTotalPaidAmount(0L);
        member.setOrderCount(0);
        member.setJoinedAt(LocalDateTime.now(clock));
        member.setVersion(0);
        try {
            members.insert(member);
            return member.getId();
        } catch (DuplicateKeyException e) {
            Member winner = members.selectByCustomerIdForShare(customerId);
            if (winner == null) {
                throw e;
            }
            return winner.getId();
        }
    }

    private String resolvePhoneLast4(long customerId) {
        CustomerBriefDTO brief = customers.findBriefs(List.of(customerId)).get(customerId);
        if (brief == null || brief.getMaskedPhone() == null) {
            return null;
        }
        String masked = brief.getMaskedPhone();
        if (masked.length() < 4) {
            return null;
        }
        String tail = masked.substring(masked.length() - 4);
        return tail.matches("\\d{4}") ? tail : null;
    }
}
