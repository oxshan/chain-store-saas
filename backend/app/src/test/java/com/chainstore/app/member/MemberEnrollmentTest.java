package com.chainstore.app.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(40)
class MemberEnrollmentTest extends IntegrationTest {

    private static final long MERCHANT = 8191L;
    private static final long OTHER_MERCHANT = 8192L;

    @Autowired
    MemberApi memberApi;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentEnrollmentsFollowTheFirstCallersCommitOrRollback(boolean rollback) throws Exception {
        long customerId = rollback ? 81_900_001L : 81_900_002L;
        ensureMerchant(MERCHANT);
        ensureMerchant(OTHER_MERCHANT);
        var pool = Executors.newFixedThreadPool(2);
        List<Future<Long>> waiters = new ArrayList<>();
        try {
            Long first = MerchantContext.callAs(MERCHANT, () -> tx.execute(caller -> {
                long id = memberApi.ensureMember(customerId);
                for (int index = 0; index < 2; index++) {
                    waiters.add(pool.submit(() -> MerchantContext.callAs(MERCHANT,
                            () -> memberApi.ensureMember(customerId))));
                }
                await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql("""
                        SELECT COUNT(*) = 2 AND SUM(INFO LIKE 'INSERT INTO mbr_member %') >= 1
                        FROM information_schema.PROCESSLIST
                        WHERE DB = DATABASE()
                          AND (INFO LIKE 'INSERT INTO mbr_member %' OR INFO LIKE 'SELECT GET_LOCK(%')
                        """).query(Boolean.class).single());
                assertThat(MerchantContext.callAs(OTHER_MERCHANT, () -> memberApi.findMemberId(customerId))).isEmpty();
                long otherId = enrollInSeparateTransaction(OTHER_MERCHANT, customerId);
                assertThat(otherId).isNotEqualTo(id);
                if (rollback) {
                    caller.setRollbackOnly();
                }
                return id;
            }));

            long winner = waiters.getFirst().get(10, TimeUnit.SECONDS);
            assertThat(waiters.getLast().get(10, TimeUnit.SECONDS)).isEqualTo(winner);
            if (rollback) {
                assertThat(winner).isNotEqualTo(first);
            } else {
                assertThat(winner).isEqualTo(first);
            }
            assertThat(jdbc.sql("SELECT id FROM mbr_member WHERE merchant_id = ? AND customer_id = ?")
                    .params(MERCHANT, customerId).query(Long.class).list()).containsExactly(winner);
            long otherId = MerchantContext.callAs(OTHER_MERCHANT, () -> memberApi.findMemberId(customerId)).orElseThrow();
            assertThat(otherId).isNotEqualTo(winner);
            assertThat(jdbc.sql("SELECT IS_FREE_LOCK(?)").param("mbr:enroll:" + MERCHANT + ":" + customerId)
                    .query(Integer.class).single()).isOne();
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void anExistingSnapshotCanEnrollAfterAnotherTransactionCommits() {
        long customerId = 81_900_003L;
        ensureMerchant(MERCHANT);
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, created_at, updated_at)
                VALUES (?, '13981900003', '入会测试', 'ACTIVE', NOW(3), NOW(3))
                """).param(customerId).update();
        MerchantContext.runAs(MERCHANT, () -> tx.executeWithoutResult(caller -> {
            assertThat(memberApi.findMemberId(customerId)).isEmpty();
            long winner = enrollInSeparateTransaction(MERCHANT, customerId);
            assertThat(jdbc.sql("SELECT id FROM mbr_member WHERE id = ?").param(winner)
                    .query(Long.class).optional()).isEmpty();
            assertThat(memberApi.ensureMember(customerId)).isEqualTo(winner);
            assertThat(memberApi.ensureMember(customerId)).isEqualTo(winner);
            caller.setRollbackOnly();
        }));
        assertThat(jdbc.sql("SELECT phone_last4 FROM mbr_member WHERE merchant_id = ? AND customer_id = ?")
                .params(MERCHANT, customerId).query(String.class).list()).containsExactly("0003");
    }

    @Test
    void callerRollbackLeavesNoMembership() {
        long customerId = 81_900_004L;
        ensureMerchant(MERCHANT);
        MerchantContext.runAs(MERCHANT, () -> {
            tx.executeWithoutResult(caller -> {
                long id = memberApi.ensureMember(customerId);
                assertThat(memberApi.findMemberId(customerId)).contains(id);
                caller.setRollbackOnly();
            });
            assertThat(memberApi.findMemberId(customerId)).isEmpty();
        });
    }

    private long enrollInSeparateTransaction(long merchantId, long customerId) {
        TransactionTemplate other = new TransactionTemplate(tx.getTransactionManager());
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return MerchantContext.callAs(merchantId, () -> other.execute(status -> memberApi.ensureMember(customerId)));
    }
}
