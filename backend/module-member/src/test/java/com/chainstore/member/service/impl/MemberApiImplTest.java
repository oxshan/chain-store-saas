package com.chainstore.member.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.model.Member;
import java.time.Clock;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;

class MemberApiImplTest {

    private final MemberMapper members = mock(MemberMapper.class);
    private final CustomerApi customers = mock(CustomerApi.class);
    private final MemberApiImpl api = new MemberApiImpl(members, customers, Clock.system(ZoneId.of("Asia/Shanghai")));

    @Test
    void existingMembershipNeedsNoLockOrCustomerLookup() {
        Member existing = new Member();
        existing.setId(5001L);
        when(members.selectByCustomerId(101L)).thenReturn(existing);

        assertThat(MerchantContext.callAs(1L, () -> api.ensureMember(101L))).isEqualTo(5001L);
        verify(members).selectByCustomerId(101L);
        verifyNoMoreInteractions(members);
        verifyNoInteractions(customers);
    }

    @Test
    void lockTimeoutDoesNotAttemptAnUnprotectedInsert() {
        when(members.acquireEnrollmentLock("mbr:enroll:1:101")).thenReturn(0);

        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> api.ensureMember(101L)))
                .isInstanceOf(CannotAcquireLockException.class);
        verify(members).selectByCustomerId(101L);
        verify(members).acquireEnrollmentLock("mbr:enroll:1:101");
        verifyNoMoreInteractions(members);
    }

    @Test
    void unrelatedDuplicateKeyIsPropagatedAndTheSessionLockIsReleased() {
        var failure = new DuplicateKeyException("主键冲突");
        when(members.acquireEnrollmentLock("mbr:enroll:1:101")).thenReturn(1);
        when(members.insert(any(Member.class))).thenThrow(failure);

        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> api.ensureMember(101L))).isSameAs(failure);
        verify(members).selectByCustomerIdForShare(101L);
        verify(members).releaseEnrollmentLock("mbr:enroll:1:101");
    }

    @Test
    void lookupOnlyUsesThePlainSelectForBothMembersAndNonMembers() {
        Member member = new Member();
        member.setId(5001L);
        when(members.selectByCustomerId(101L)).thenReturn(member);

        MerchantContext.runAs(1L, () -> {
            assertThat(api.findMemberId(101L)).contains(5001L);
            assertThat(api.findMemberId(102L)).isEmpty();
        });

        verify(members).selectByCustomerId(101L);
        verify(members).selectByCustomerId(102L);
        verifyNoMoreInteractions(members);
        verifyNoInteractions(customers);
    }

    @Test
    void lookupRequiresMerchantContextBeforeAccessingData() {
        assertThatThrownBy(() -> api.findMemberId(101L)).isInstanceOf(MissingMerchantContextException.class);
        verifyNoInteractions(members, customers);
    }

    @Test
    void lookupPropagatesQueryFailure() {
        var failure = new DataAccessResourceFailureException("会员查询失败");
        when(members.selectByCustomerId(101L)).thenThrow(failure);

        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> api.findMemberId(101L))).isSameAs(failure);
    }
}
