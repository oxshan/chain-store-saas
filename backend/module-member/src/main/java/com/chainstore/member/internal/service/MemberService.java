package com.chainstore.member.internal.service;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.internal.entity.Member;
import com.chainstore.member.internal.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 入会：按 (商户, 顾客) 幂等建会员。 */
@Service
public class MemberService implements MemberApi {

    private final MemberMapper members;
    private final Clock clock;

    public MemberService(MemberMapper members, Clock clock) {
        this.members = members;
        this.clock = clock;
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
}
