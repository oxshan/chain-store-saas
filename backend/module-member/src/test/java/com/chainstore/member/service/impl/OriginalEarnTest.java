package com.chainstore.member.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.mapper.PointsLedgerMapper;
import com.chainstore.member.model.Member;
import com.chainstore.member.model.PointsLedger;
import java.time.Clock;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class OriginalEarnTest {

    private final MemberMapper members = mock(MemberMapper.class);
    private final PointsLedgerMapper ledgers = mock(PointsLedgerMapper.class);
    private final PointsLedgerServiceImpl service = new PointsLedgerServiceImpl(members, ledgers, Clock.systemUTC());

    @Test
    void invalidBusinessNumberFailsBeforeLookup() {
        for (String key : new String[]{null, " ", "x".repeat(65)}) {
            assertThatThrownBy(() -> service.findOriginalEarnedPoints(1L, key))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(MemberErrorCode.BIZ_NO_REQUIRED));
        }
        verifyNoInteractions(members, ledgers);
    }

    @Test
    void acceptsMaximumKeyAndPoints() {
        String key = "x".repeat(64);
        prepareEarn(key);
        assertThat(service.findOriginalEarnedPoints(1L, key)).hasValue(Integer.MAX_VALUE);
    }

    @Test
    void rejectsInconsistentLedgerWithoutExposingDetails() {
        assertConflict(row -> row.setMemberId(null));
        assertConflict(row -> row.setMemberId(2L));
        assertConflict(row -> row.setBizType(PointsBizType.USE_RETURN));
        assertConflict(row -> row.setBizNo("pay"));
        assertConflict(row -> row.setChangePoints(null));
        assertConflict(row -> row.setChangePoints(-1));
        assertConflict(row -> row.setBalanceAfter(null));
        assertConflict(row -> row.setBalanceAfter(0));
    }

    private void assertConflict(Consumer<PointsLedger> corrupt) {
        corrupt.accept(prepareEarn("PAY"));
        assertThatThrownBy(() -> service.findOriginalEarnedPoints(1L, "PAY"))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
                    assertThat(e.getMessage()).isEqualTo(MemberErrorCode.POINTS_BIZ_NO_CONFLICT.msg());
                });
    }

    private PointsLedger prepareEarn(String key) {
        PointsLedger row = new PointsLedger();
        row.setBizType(PointsBizType.EARN);
        row.setBizNo(key);
        row.setMemberId(1L);
        row.setChangePoints(Integer.MAX_VALUE);
        row.setBalanceAfter(Integer.MAX_VALUE);
        when(members.selectById(1L)).thenReturn(new Member());
        when(ledgers.selectByBiz(PointsBizType.EARN, key)).thenReturn(row);
        return row;
    }
}
