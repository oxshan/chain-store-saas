package com.chainstore.member.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.member.mapper.MemberStatsMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MemberStatsApiImplTest {

    @Mock
    private MemberStatsMapper memberStatsMapper;

    private MemberStatsApiImpl api;

    @BeforeEach
    void setUp() {
        api = new MemberStatsApiImpl(memberStatsMapper);
    }

    @Test
    void countNewMembersRequiresMerchantContext() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 20, 0, 0);

        assertThatThrownBy(() -> api.countNewMembers(start, end))
                .isInstanceOf(MissingMerchantContextException.class);
        verifyNoInteractions(memberStatsMapper);
    }

    @Test
    void countNewMembersRejectsNullBounds() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 19, 0, 0);

        assertThatThrownBy(() -> MerchantContext.callAs(2001L, () -> api.countNewMembers(null, time)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MerchantContext.callAs(2001L, () -> api.countNewMembers(time, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(memberStatsMapper);
    }

    @Test
    void countNewMembersReturnsZeroForEmptyOrReversedRange() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 18, 23, 59, 59);

        long equalRange = MerchantContext.callAs(2001L, () -> api.countNewMembers(t1, t1));
        long reversedRange = MerchantContext.callAs(2001L, () -> api.countNewMembers(t1, t0));

        assertThat(equalRange).isZero();
        assertThat(reversedRange).isZero();
        verifyNoInteractions(memberStatsMapper);
    }

    @Test
    void countNewMembersDelegatesValidRangeToMapper() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 20, 0, 0);
        when(memberStatsMapper.countNewMembers(start, end)).thenReturn(5L);

        long count = MerchantContext.callAs(2001L, () -> api.countNewMembers(start, end));

        assertThat(count).isEqualTo(5L);
        verify(memberStatsMapper).countNewMembers(start, end);
    }
}
