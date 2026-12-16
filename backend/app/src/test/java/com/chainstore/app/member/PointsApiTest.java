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
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.service.MemberJoinService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 会员模块对其他模块的契约：会员查询与入会、积分记账幂等、并发与商户隔离。 */
class PointsApiTest extends IntegrationTest {

    private static final long A = 8101L;
    private static final long B = 8102L;
    private static final long CUSTOMER = 81_000_001L;

    @Autowired
    MemberApi memberApi;
    @Autowired
    PointsApi pointsApi;
    @Autowired
    MemberJoinService joinService;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void cleanUp() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM plat_merchant_setting WHERE merchant_id IN (?, ?)").params(A, B).update();
    }

    /** 在商户上下文和一个事务里执行（模拟调用方的业务事务）。 */
    private <T> T inTx(long merchantId, Supplier<T> action) {
        return MerchantContext.callAs(merchantId, () -> tx.execute(status -> action.get()));
    }

    private long member(long merchantId, long customerId) {
        return inTx(merchantId, () -> memberApi.ensureMember(customerId));
    }

    private void givePoints(long merchantId, long memberId, int points) {
        inTx(merchantId, () -> pointsApi.returnUsed(memberId, points, "seed-" + System.nanoTime()));
    }

    private int balance(long memberId) {
        return jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?").param(memberId).query(Integer.class).single();
    }

    private long ledgerCount(long memberId) {
        return jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ?").param(memberId).query(Long.class).single();
    }

    private void setRules(long merchantId, int earnPerYuan, int pointsPerYuan, int maxRatio) {
        jdbc.sql("""
                INSERT INTO plat_merchant_setting
                    (merchant_id, points_earn_per_yuan, points_per_yuan, points_max_deduct_ratio, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(merchantId, earnPerYuan, pointsPerYuan, maxRatio).update();
    }

    private static void assertBizError(Runnable action, MemberErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(code);
    }

    // ---------- 入会 ----------

    @Test
    void ensureMemberIsIdempotentAndJoinedAtIsOnlyWrittenOnce() {
        long first = member(A, CUSTOMER);
        LocalDateTime joinedAt = jdbc.sql("SELECT joined_at FROM mbr_member WHERE id = ?").param(first)
                .query(LocalDateTime.class).single();

        long second = member(A, CUSTOMER);

        assertThat(second).isEqualTo(first);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id = ? AND customer_id = ?").params(A, CUSTOMER)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT joined_at FROM mbr_member WHERE id = ?").param(first).query(LocalDateTime.class).single())
                .isEqualTo(joinedAt);
        assertThat(balance(first)).isZero();
    }

    @Test
    @Timeout(60)
    void concurrentEnsureMemberCreatesExactlyOneMember() throws Exception {
        List<Long> ids = runConcurrently(8, i -> member(A, CUSTOMER));

        assertThat(Set.copyOf(ids)).hasSize(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id = ? AND customer_id = ?").params(A, CUSTOMER)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void ensureMemberNeedsAMerchantContext() {
        assertThatThrownBy(() -> memberApi.ensureMember(CUSTOMER)).isInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void loginEventFromTheOutboxMakesTheCustomerAMemberOfThatMerchantOnly() {
        // 与 F4 写进 sys_mq_outbox 的消息体同格式：ID 序列化成字符串
        joinService.onLoginEvent("{\"customerId\":\"" + CUSTOMER + "\",\"merchantId\":\"" + A + "\"}");
        joinService.onLoginEvent("{\"customerId\":\"" + CUSTOMER + "\",\"merchantId\":\"" + A + "\"}"); // 重复投递

        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id = ? AND customer_id = ?").params(A, CUSTOMER)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id = ? AND customer_id = ?").params(B, CUSTOMER)
                .query(Long.class).single()).isZero();
    }

    @Test
    void malformedLoginEventsAreIgnored() {
        joinService.onLoginEvent("not json");
        joinService.onLoginEvent("{\"customerId\":\"" + CUSTOMER + "\"}");

        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE customer_id = ?").param(CUSTOMER)
                .query(Long.class).single()).isZero();
    }

    // ---------- 商户隔离 ----------

    @Test
    void findMemberIdNeverEnrollsCustomersOrCreatesSettings() {
        long memberId = member(A, CUSTOMER);

        assertThat(inTx(A, () -> memberApi.findMemberId(CUSTOMER))).contains(memberId);
        assertThat(inTx(A, () -> memberApi.findMemberId(CUSTOMER + 1))).isEmpty();
        assertThat(inTx(B, () -> memberApi.findMemberId(CUSTOMER))).isEmpty();

        assertThat(jdbc.sql("SELECT id FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B)
                .query(Long.class).list()).containsExactly(memberId);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B)
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM plat_merchant_setting WHERE merchant_id IN (?, ?)").params(A, B)
                .query(Long.class).single()).isZero();
    }

    @Test
    void findMemberIdReturnsOnlyTheCurrentMerchantsIdForTheSameCustomer() {
        long inA = member(A, CUSTOMER);
        long inB = member(B, CUSTOMER);

        assertThat(inB).isNotEqualTo(inA);
        assertThat(inTx(A, () -> memberApi.findMemberId(CUSTOMER))).contains(inA);
        assertThat(inTx(B, () -> memberApi.findMemberId(CUSTOMER))).contains(inB);
        assertThatThrownBy(() -> memberApi.findMemberId(CUSTOMER)).isInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void theSameCustomerHasSeparateMembersAndPointsInEachMerchant() {
        long inA = member(A, CUSTOMER);
        long inB = member(B, CUSTOMER);
        inTx(A, () -> pointsApi.earn(inA, 50_000, "PAY-ISO-1"));

        assertThat(jdbc.sql("SELECT merchant_id FROM plat_merchant_setting WHERE merchant_id IN (?, ?)")
                .params(A, B).query(Long.class).list()).containsExactly(A);
        assertThat(inB).isNotEqualTo(inA);
        assertThat(balance(inA)).isEqualTo(500);
        assertThat(balance(inB)).isZero();

        // B 商户的上下文里，A 的会员一律"不存在"，读不到、扣不了、加不了
        assertBizError(() -> inTx(B, () -> pointsApi.use(inA, 10, "ORD-ISO-1")), MemberErrorCode.MEMBER_NOT_FOUND);
        assertBizError(() -> inTx(B, () -> pointsApi.earn(inA, 10_000, "PAY-ISO-2")), MemberErrorCode.MEMBER_NOT_FOUND);
        assertBizError(() -> inTx(B, () -> pointsApi.returnUsed(inA, 10, "ORD-ISO-2")), MemberErrorCode.MEMBER_NOT_FOUND);
        assertBizError(() -> inTx(B, () -> pointsApi.revokeEarned(inA, 10, "RF-ISO-1")), MemberErrorCode.MEMBER_NOT_FOUND);
        assertBizError(() -> MerchantContext.runAs(B, () -> pointsApi.quoteDeduction(inA, 10_000, 100)),
                MemberErrorCode.MEMBER_NOT_FOUND);
        assertThat(balance(inA)).isEqualTo(500);
        assertThat(ledgerCount(inA)).isEqualTo(1);

        // 同一个业务单号在两个商户各记各的账
        PointsChangeDTO inBChange = inTx(B, () -> pointsApi.earn(inB, 20_000, "PAY-ISO-1"));
        assertThat(inBChange.isDuplicate()).isFalse();
        assertThat(balance(inB)).isEqualTo(200);
    }

    // ---------- 记账 ----------

    @Test
    void earnRoundsDownUsesTheMerchantRuleAndUpdatesTheTotalsOnce() {
        setRules(A, 2, 100, 50);
        long memberId = member(A, CUSTOMER);

        PointsChangeDTO first = inTx(A, () -> pointsApi.earn(memberId, 12_345, "PAY-1"));
        PointsChangeDTO again = inTx(A, () -> pointsApi.earn(memberId, 12_345, "PAY-1"));

        assertThat(first.getChangePoints()).isEqualTo(246); // 123.45 元 × 2 = 246.9 → 246
        assertThat(first.getBalanceAfter()).isEqualTo(246);
        assertThat(first.isDuplicate()).isFalse();
        assertThat(again).isEqualTo(new PointsChangeDTO(first.getLedgerId(), memberId, PointsBizType.EARN, 246, 246, true));
        assertThat(balance(memberId)).isEqualTo(246);
        assertThat(ledgerCount(memberId)).isEqualTo(1);
        var totals = jdbc.sql("SELECT total_paid_amount, order_count, last_order_at FROM mbr_member WHERE id = ?")
                .param(memberId).query().singleRow();
        assertThat(totals.get("total_paid_amount")).isEqualTo(12_345L);
        assertThat(totals.get("order_count")).isEqualTo(1);
        assertThat(totals.get("last_order_at")).isNotNull();

        // 实付不足 1 元：记一条 0 积分的发放，累计实付和订单数照样累加
        PointsChangeDTO small = inTx(A, () -> pointsApi.earn(memberId, 49, "PAY-2"));
        assertThat(small.getChangePoints()).isZero();
        assertThat(small.getBalanceAfter()).isEqualTo(246);
        assertThat(jdbc.sql("SELECT order_count FROM mbr_member WHERE id = ?").param(memberId).query(Integer.class).single())
                .isEqualTo(2);
    }

    @Test
    void useDeductsOnceAndRejectsAnOverdraft() {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 100);

        PointsChangeDTO used = inTx(A, () -> pointsApi.use(memberId, 60, "ORD-1"));
        PointsChangeDTO replay = inTx(A, () -> pointsApi.use(memberId, 60, "ORD-1"));

        assertThat(used.getChangePoints()).isEqualTo(-60);
        assertThat(used.getBalanceAfter()).isEqualTo(40);
        assertThat(replay.isDuplicate()).isTrue();
        assertThat(replay.getLedgerId()).isEqualTo(used.getLedgerId());
        assertThat(balance(memberId)).isEqualTo(40);

        assertBizError(() -> inTx(A, () -> pointsApi.use(memberId, 41, "ORD-2")), MemberErrorCode.POINTS_INSUFFICIENT);
        assertThat(balance(memberId)).isEqualTo(40);

        // 余额已经不够第二次扣，但同一单号重放仍然返回第一次的结果，而不是"余额不足"
        inTx(A, () -> pointsApi.use(memberId, 40, "ORD-3"));
        assertThat(inTx(A, () -> pointsApi.use(memberId, 40, "ORD-3")).isDuplicate()).isTrue();
        assertThat(balance(memberId)).isZero();
    }

    @Test
    void returnUsedIsIdempotentPerBizNo() {
        long memberId = member(A, CUSTOMER);

        inTx(A, () -> pointsApi.returnUsed(memberId, 30, "CANCEL-1"));
        inTx(A, () -> pointsApi.returnUsed(memberId, 30, "CANCEL-1"));
        inTx(A, () -> pointsApi.returnUsed(memberId, 5, "REFUND-1"));

        assertThat(balance(memberId)).isEqualTo(35);
        assertThat(ledgerCount(memberId)).isEqualTo(2);
    }

    @Test
    void revokeEarnedDeductsDownToZeroAndRecordsTheShortfall() {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 30);

        PointsChangeDTO full = inTx(A, () -> pointsApi.revokeEarned(memberId, 10, "RF-1"));
        PointsChangeDTO partial = inTx(A, () -> pointsApi.revokeEarned(memberId, 50, "RF-2"));
        PointsChangeDTO replay = inTx(A, () -> pointsApi.revokeEarned(memberId, 50, "RF-2"));

        assertThat(full.getChangePoints()).isEqualTo(-10);
        assertThat(partial.getChangePoints()).isEqualTo(-20);
        assertThat(partial.getBalanceAfter()).isZero();
        assertThat(replay.isDuplicate()).isTrue();
        assertThat(balance(memberId)).isZero();
        assertThat(jdbc.sql("SELECT remark FROM mbr_points_ledger WHERE id = ?").param(partial.getLedgerId())
                .query(String.class).single()).isEqualTo("应撤回 50 积分，余额不足，差额 30 积分未扣回");
        assertThat(jdbc.sql("SELECT remark FROM mbr_points_ledger WHERE id = ?").param(full.getLedgerId())
                .query(String.class).optional()).isEmpty();
    }

    @Test
    void theLedgerBalanceAlwaysMatchesTheMemberBalance() {
        long memberId = member(A, CUSTOMER);
        inTx(A, () -> pointsApi.earn(memberId, 30_000, "PAY-L1"));
        inTx(A, () -> pointsApi.use(memberId, 120, "ORD-L1"));
        inTx(A, () -> pointsApi.returnUsed(memberId, 20, "ORD-L1-R"));
        inTx(A, () -> pointsApi.revokeEarned(memberId, 500, "RF-L1"));
        inTx(A, () -> pointsApi.earn(memberId, 8_800, "PAY-L2"));

        List<int[]> rows = jdbc.sql("SELECT change_points, balance_after FROM mbr_points_ledger WHERE member_id = ? ORDER BY id")
                .param(memberId).query((rs, i) -> new int[] {rs.getInt(1), rs.getInt(2)}).list();
        int running = 0;
        for (int[] row : rows) {
            running += row[0];
            assertThat(row[1]).isEqualTo(running).isNotNegative();
        }
        assertThat(rows).hasSize(5);
        assertThat(balance(memberId)).isEqualTo(running).isEqualTo(88);
    }

    @Test
    void invalidArgumentsAreRejected() {
        long memberId = member(A, CUSTOMER);

        assertBizError(() -> inTx(A, () -> pointsApi.use(memberId, 0, "ORD-X")), MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        assertBizError(() -> inTx(A, () -> pointsApi.returnUsed(memberId, -1, "ORD-X")), MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        assertBizError(() -> inTx(A, () -> pointsApi.revokeEarned(memberId, 0, "RF-X")), MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        assertBizError(() -> inTx(A, () -> pointsApi.earn(memberId, -1, "PAY-X")), MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        assertBizError(() -> inTx(A, () -> pointsApi.earn(memberId, 100, " ")), MemberErrorCode.BIZ_NO_REQUIRED);
        assertBizError(() -> inTx(A, () -> pointsApi.returnUsed(memberId, 1, "X".repeat(65))), MemberErrorCode.BIZ_NO_REQUIRED);
        assertBizError(() -> inTx(A, () -> pointsApi.use(Long.MAX_VALUE, 1, "ORD-X")), MemberErrorCode.MEMBER_NOT_FOUND);
        assertThat(ledgerCount(memberId)).isZero();
    }

    @Test
    void aBizNoAlreadyUsedForAnotherMemberIsAConflict() {
        long first = member(A, CUSTOMER);
        long second = member(A, CUSTOMER + 1);
        inTx(A, () -> pointsApi.returnUsed(first, 10, "SHARED-1"));

        assertBizError(() -> inTx(A, () -> pointsApi.returnUsed(second, 10, "SHARED-1")), MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        assertThat(balance(second)).isZero();
    }

    @Test
    void aRolledBackCallerTransactionLeavesNoPoints() {
        long memberId = member(A, CUSTOMER);

        assertThatThrownBy(() -> MerchantContext.runAs(A, () -> tx.executeWithoutResult(status -> {
            pointsApi.returnUsed(memberId, 10, "ORD-RB");
            throw new IllegalStateException("下单后续步骤失败");
        }))).isInstanceOf(IllegalStateException.class);

        assertThat(balance(memberId)).isZero();
        assertThat(ledgerCount(memberId)).isZero();
        // 回滚后同一单号可以重新记账
        assertThat(inTx(A, () -> pointsApi.returnUsed(memberId, 10, "ORD-RB")).isDuplicate()).isFalse();
    }

    // ---------- 并发 ----------

    @Test
    @Timeout(120)
    void concurrentUsesNeverOverdraw() throws Exception {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 100);
        AtomicInteger insufficient = new AtomicInteger();

        List<Boolean> results = runConcurrently(20, i -> {
            try {
                inTx(A, () -> pointsApi.use(memberId, 10, "ORD-C-" + i));
                return true;
            } catch (BizException e) {
                assertThat(e.errorCode()).isEqualTo(MemberErrorCode.POINTS_INSUFFICIENT);
                insufficient.incrementAndGet();
                return false;
            }
        });

        assertThat(results.stream().filter(ok -> ok).count()).isEqualTo(10);
        assertThat(insufficient).hasValue(10);
        assertThat(balance(memberId)).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE'").param(memberId)
                .query(Long.class).single()).isEqualTo(10);
        assertThat(jdbc.sql("SELECT MIN(balance_after) FROM mbr_points_ledger WHERE member_id = ?").param(memberId)
                .query(Integer.class).single()).isZero();
    }

    @Test
    @Timeout(120)
    void concurrentDuplicateCallsPostOnlyOnce() throws Exception {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 100);

        List<PointsChangeDTO> results = runConcurrently(10, i -> inTx(A, () -> pointsApi.use(memberId, 30, "ORD-DUP")));

        assertThat(results).extracting(PointsChangeDTO::getLedgerId).containsOnly(results.getFirst().getLedgerId());
        assertThat(results).extracting(PointsChangeDTO::getBalanceAfter).containsOnly(70);
        assertThat(results.stream().filter(r -> !r.isDuplicate()).count()).isEqualTo(1);
        assertThat(balance(memberId)).isEqualTo(70);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE'").param(memberId)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @Timeout(120)
    void concurrentEarnsOnDifferentMembersDoNotBlockEachOther() throws Exception {
        // 先建好商户设置行：首次并发补建默认设置是平台模块的事，这里只测会员行锁互不阻塞
        setRules(A, 1, 100, 50);
        List<Long> memberIds = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            memberIds.add(member(A, CUSTOMER + 100 + i));
        }

        runConcurrently(8, i -> inTx(A, () -> pointsApi.earn(memberIds.get(i), 10_000, "PAY-M-" + i)));

        for (long memberId : memberIds) {
            assertThat(balance(memberId)).isEqualTo(100);
        }
    }

    // ---------- 抵扣试算 ----------

    @Test
    void quoteUsesDefaultsWithoutCreatingSettingsOrPostingPoints() {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 1000);
        setRules(B, 2, 200, 30);

        assertThat(inTx(A, () -> pointsApi.quoteDeduction(memberId, 1000, 0)))
                .isEqualTo(new PointsQuoteDTO(0, 0));
        assertThat(inTx(A, () -> pointsApi.quoteDeduction(memberId, 1000, 1000)))
                .isEqualTo(new PointsQuoteDTO(500, 500));

        assertThat(jdbc.sql("SELECT merchant_id FROM plat_merchant_setting WHERE merchant_id IN (?, ?)")
                .params(A, B).query(Long.class).list()).containsExactly(B);
        assertThat(balance(memberId)).isEqualTo(1000);
        assertThat(ledgerCount(memberId)).isEqualTo(1);
    }

    @Test
    void quoteUsesStoredRulesWithoutLockingMemberMerchantOrSettings() {
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 1000);
        setRules(A, 2, 200, 30);
        TransactionTemplate other = new TransactionTemplate(tx.getTransactionManager());
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        MerchantContext.runAs(A, () -> tx.executeWithoutResult(caller -> {
            assertThat(pointsApi.quoteDeduction(memberId, 1000, 1000)).isEqualTo(new PointsQuoteDTO(600, 300));
            other.executeWithoutResult(probe -> {
                assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ? FOR UPDATE NOWAIT")
                        .param(memberId).query(Integer.class).single()).isEqualTo(1000);
                assertThat(jdbc.sql("SELECT id FROM plat_merchant WHERE id = ? FOR UPDATE NOWAIT")
                        .param(A).query(Long.class).single()).isEqualTo(A);
                assertThat(jdbc.sql("SELECT points_per_yuan FROM plat_merchant_setting WHERE merchant_id = ? FOR UPDATE NOWAIT")
                        .param(A).query(Integer.class).single()).isEqualTo(200);
            });
        }));
        assertThat(ledgerCount(memberId)).isEqualTo(1);
    }

    @Test
    void quoteFollowsTheRatioTheBalanceAndRoundsDownToTheCent() {
        setRules(A, 1, 100, 50);
        long memberId = member(A, CUSTOMER);
        givePoints(A, memberId, 5000);

        assertThat(MerchantContext.callAs(A, () -> pointsApi.quoteDeduction(memberId, 3333, Integer.MAX_VALUE)))
                .isEqualTo(new PointsQuoteDTO(1666, 1666));
        assertThat(MerchantContext.callAs(A, () -> pointsApi.quoteDeduction(memberId, 100_000, Integer.MAX_VALUE)))
                .isEqualTo(new PointsQuoteDTO(5000, 5000));
        assertThat(MerchantContext.callAs(A, () -> pointsApi.quoteDeduction(memberId, 100_000, 0)))
                .isEqualTo(new PointsQuoteDTO(0, 0));

        jdbc.sql("UPDATE plat_merchant_setting SET points_per_yuan = 150, points_max_deduct_ratio = 100 WHERE merchant_id = ?")
                .param(A).update();
        assertThat(MerchantContext.callAs(A, () -> pointsApi.quoteDeduction(memberId, 100_000, 1000)))
                .isEqualTo(new PointsQuoteDTO(999, 666));
        assertBizError(() -> MerchantContext.runAs(A, () -> pointsApi.quoteDeduction(memberId, -1, 10)),
                MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        // 试算不记账
        assertThat(balance(memberId)).isEqualTo(5000);
    }

    // ---------- 工具 ----------

    @FunctionalInterface
    interface Task<T> {
        T run(int index) throws Exception;
    }

    /** 让 n 个任务尽量同时开始，等全部完成后按顺序返回结果；有超时，结束时一定关掉线程池。 */
    private static <T> List<T> runConcurrently(int n, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                Callable<T> callable = () -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return task.run(index);
                };
                futures.add(pool.submit(callable));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            go.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

}
