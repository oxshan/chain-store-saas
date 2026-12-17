package com.chainstore.app.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class OriginalEarnIntegrationTest extends IntegrationTest {

    private static final long A = 8197L;
    private static final long B = 8198L;
    private static final String KEY = "PAY-ORIGINAL";

    @Autowired
    MemberApi members;
    @Autowired
    PointsApi points;
    @Autowired
    JdbcClient jdbc;

    private long memberId;

    @BeforeEach
    void prepareMember() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM plat_merchant_setting WHERE merchant_id IN (?, ?)").params(A, B).update();
        memberId = MerchantContext.callAs(A, () -> members.ensureMember(8197001L));
    }

    @Test
    void missingEarnDoesNotCreateSettingsOrLedgerAndZeroIsPresent() {
        MerchantContext.runAs(A, () -> {
            assertThat(points.findOriginalEarnedPoints(memberId, KEY)).isEmpty();
            assertThat(jdbc.sql("SELECT COUNT(*) FROM plat_merchant_setting WHERE merchant_id = ?")
                    .param(A).query(Integer.class).single()).isZero();
            assertThat(ledgerCount()).isZero();

            points.returnUsed(memberId, 10, KEY);
            points.use(memberId, 5, KEY);
            assertThat(points.findOriginalEarnedPoints(memberId, KEY)).isEmpty();
            points.earn(memberId, 1, KEY);
            assertThat(points.findOriginalEarnedPoints(memberId, KEY)).hasValue(0);
            assertThat(ledgerCount()).isEqualTo(3);
        });
    }

    @Test
    void changedRulesDuplicateAndReversalPreserveOriginalAward() {
        MerchantContext.runAs(A, () -> {
            assertThat(points.earn(memberId, 12345, KEY).getChangePoints()).isEqualTo(123);
            assertThat(jdbc.sql("UPDATE plat_merchant_setting SET points_earn_per_yuan = 5 WHERE merchant_id = ?")
                    .param(A).update()).isOne();
            assertThat(points.earn(memberId, 99999, KEY).isDuplicate()).isTrue();
            points.revokeEarned(memberId, 23, KEY);

            assertThat(points.findOriginalEarnedPoints(memberId, KEY)).hasValue(123);
            assertThat(points.findOriginalEarnedPoints(memberId, KEY)).hasValue(123);
            assertThat(ledgerCount()).isEqualTo(2);
            assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                    .param(memberId).query(Integer.class).single()).isEqualTo(100);
        });
    }

    @Test
    void sameKeyRequiresCurrentMerchantAndOriginalMember() {
        MerchantContext.runAs(A, () -> {
            points.earn(memberId, 500, KEY);
            long other = members.ensureMember(8197002L);
            assertRejected(other, MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        });
        MerchantContext.runAs(B, () -> {
            long local = members.ensureMember(8197001L);
            assertRejected(memberId, MemberErrorCode.MEMBER_NOT_FOUND);
            assertThat(points.findOriginalEarnedPoints(local, KEY)).isEmpty();
            points.earn(local, 700, KEY);
            assertThat(points.findOriginalEarnedPoints(local, KEY)).hasValue(7);
            assertRejected(memberId, MemberErrorCode.MEMBER_NOT_FOUND);
        });
        MerchantContext.runAs(A, () -> assertThat(points.findOriginalEarnedPoints(memberId, KEY)).hasValue(5));
        assertThatThrownBy(() -> points.findOriginalEarnedPoints(memberId, KEY))
                .isInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void negativeEarnIsRejectedWithoutRepair() {
        MerchantContext.runAs(A, () -> {
            points.earn(memberId, 500, KEY);
            jdbc.sql("UPDATE mbr_points_ledger SET change_points = -1 WHERE member_id = ?").param(memberId).update();
            assertRejected(memberId, MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
            assertThat(jdbc.sql("SELECT change_points FROM mbr_points_ledger WHERE member_id = ?")
                    .param(memberId).query(Integer.class).single()).isEqualTo(-1);
        });
    }

    private int ledgerCount() {
        return jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ?")
                .param(memberId).query(Integer.class).single();
    }

    private void assertRejected(long id, MemberErrorCode code) {
        assertThatThrownBy(() -> points.findOriginalEarnedPoints(id, KEY))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(code);
                    assertThat(e.getMessage()).isEqualTo(code.msg());
                    assertThat(e.data()).isNull();
                });
    }
}
