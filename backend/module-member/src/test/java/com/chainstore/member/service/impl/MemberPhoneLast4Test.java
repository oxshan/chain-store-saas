package com.chainstore.member.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.dto.MemberPageReqDTO;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.mapper.PointsLedgerMapper;
import com.chainstore.member.model.Member;
import com.chainstore.platform.api.ShopDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 会员手机号后四位写入与筛选路由（issue #40）。 */
class MemberPhoneLast4Test {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void ensureMemberWritesPhoneLast4FromCustomerBrief() {
        MemberMapper mapper = mock(MemberMapper.class);
        CustomerApi customers = mock(CustomerApi.class);
        when(mapper.selectByCustomerId(101L)).thenReturn(null);
        when(mapper.acquireEnrollmentLock("mbr:enroll:1:101")).thenReturn(1);
        when(customers.findBriefs(List.of(101L)))
                .thenReturn(Map.of(101L, new CustomerBriefDTO(101L, "138****8821", "林知夏")));
        when(mapper.insert(any(Member.class))).thenAnswer(inv -> {
            Member m = inv.getArgument(0);
            m.setId(5001L);
            return 1;
        });

        MemberApiImpl api = new MemberApiImpl(mapper, customers, CLOCK);
        long id = MerchantContext.callAs(1L, () -> api.ensureMember(101L));

        assertThat(id).isEqualTo(5001L);
        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getPhoneLast4()).isEqualTo("8821");
    }

    @Test
    void ensureMemberLeavesPhoneLast4NullWhenCustomerMissingOrUnparseable() {
        MemberMapper mapper = mock(MemberMapper.class);
        CustomerApi customers = mock(CustomerApi.class);
        when(mapper.selectByCustomerId(102L)).thenReturn(null);
        when(mapper.acquireEnrollmentLock("mbr:enroll:1:102")).thenReturn(1);
        when(customers.findBriefs(List.of(102L))).thenReturn(Map.of(102L, new CustomerBriefDTO(102L, "****", null)));
        when(mapper.insert(any(Member.class))).thenAnswer(inv -> {
            Member m = inv.getArgument(0);
            m.setId(5002L);
            return 1;
        });

        MemberApiImpl api = new MemberApiImpl(mapper, customers, CLOCK);
        MerchantContext.callAs(1L, () -> api.ensureMember(102L));

        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getPhoneLast4()).isNull();
    }

    @Test
    void pageFiltersLast4OnMemberTableAndFullPhoneViaCustomerApi() {
        MemberMapper members = mock(MemberMapper.class);
        PointsLedgerMapper ledgers = mock(PointsLedgerMapper.class);
        CustomerApi customers = mock(CustomerApi.class);
        ShopDirectory shops = mock(ShopDirectory.class);
        MemberServiceImpl service = new MemberServiceImpl(members, ledgers, customers, shops);

        MemberPageReqDTO last4Req = new MemberPageReqDTO();
        last4Req.setPhone("8821");
        service.page(last4Req);
        verify(customers, never()).findIdsByPhone(any());
        verify(members).selectMemberPage(any(), isNull(), eq("8821"), isNull(), isNull());

        MemberPageReqDTO fullReq = new MemberPageReqDTO();
        fullReq.setPhone("13800008821");
        when(customers.findIdsByPhone("13800008821")).thenReturn(List.of(101L));
        service.page(fullReq);
        verify(members).selectMemberPage(any(), eq(List.of(101L)), isNull(), isNull(), isNull());

        MemberPageReqDTO badReq = new MemberPageReqDTO();
        badReq.setPhone("882");
        assertThatThrownBy(() -> service.page(badReq))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(MemberErrorCode.PHONE_FILTER_INVALID));
    }
}
