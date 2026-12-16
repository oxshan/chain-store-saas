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
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(40)
class MemberEnrollmentTest extends IntegrationTest {

    private static final long MERCHANT = 8191L;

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
                        SELECT COUNT(*) FROM information_schema.PROCESSLIST
                        WHERE DB = DATABASE() AND INFO LIKE 'INSERT INTO mbr_member %'
                        """).query(Integer.class).single() == 2);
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
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
