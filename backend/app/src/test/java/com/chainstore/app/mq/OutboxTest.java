package com.chainstore.app.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.mq.MqMessage;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.mq.MqSendException;
import com.chainstore.common.mq.MqSender;
import com.chainstore.common.mq.OutboxDispatcher;
import com.chainstore.common.tenant.MerchantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** 本地消息表：同事务写入、到期投递、延时、失败重试、幂等登记。消息队列用可控的假实现，时钟可拨动。 */
@Import(OutboxTest.Config.class)
class OutboxTest extends IntegrationTest {

    static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    /** 可拨动的时钟：投递器的退避和延时都按它计算。 */
    static final class MutableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-15T02:00:00Z"));

        @Override
        public ZoneId getZone() {
            return SHANGHAI;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        void advanceSeconds(long seconds) {
            now.updateAndGet(i -> i.plusSeconds(seconds));
        }
    }

    static final class RecordingSender implements MqSender {
        final List<MqMessage> sent = new CopyOnWriteArrayList<>();
        volatile boolean failing;
        volatile CountDownLatch hold;
        volatile CountDownLatch entered = new CountDownLatch(1);

        @Override
        public void send(MqMessage message) {
            if (failing) {
                throw new MqSendException("broker down", null);
            }
            entered.countDown();
            CountDownLatch latch = hold;
            if (latch != null) {
                try {
                    latch.await(20, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            sent.add(message);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }

        @Bean
        RecordingSender recordingSender() {
            return new RecordingSender();
        }
    }

    record OrderTimeout(String orderNo, Long orderId) {
    }

    @Autowired
    MqOutbox outbox;
    @Autowired
    OutboxDispatcher dispatcher;
    @Autowired
    RecordingSender sender;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate tx;

    @BeforeEach
    void reset() {
        jdbc.sql("DELETE FROM sys_mq_outbox").update();
        sender.sent.clear();
        sender.failing = false;
        sender.hold = null;
        sender.entered = new CountDownLatch(1);
    }

    private Map<String, Object> row(String msgKey) {
        return jdbc.sql("SELECT * FROM sys_mq_outbox WHERE msg_key = ?").param(msgKey).query().singleRow();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    @Test
    void publishedMessageIsStoredPendingThenDeliveredAndMarkedSent() {
        tx.executeWithoutResult(s -> MerchantContext.runAs(77L,
                () -> assertThat(outbox.publish("order-timeout", "cancel", "order-timeout:1", new OrderTimeout("202612151000000001", 9007199254740993L))).isTrue()));

        Map<String, Object> pending = row("order-timeout:1");
        assertThat(pending.get("status")).isEqualTo("PENDING");
        assertThat(pending.get("merchant_id")).isEqualTo(77L);
        assertThat(pending.get("deliver_at")).isNull();
        assertThat(sender.sent).isEmpty();

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(sender.sent).singleElement().satisfies(message -> {
            assertThat(message.topic()).isEqualTo("order-timeout");
            assertThat(message.tag()).isEqualTo("cancel");
            assertThat(message.key()).isEqualTo("order-timeout:1");
            // 消息体里的 ID 也按接口约定是字符串
            assertThat(message.payload()).contains("\"orderNo\"").containsPattern("\"orderId\":\\s*\"9007199254740993\"");
        });
        assertThat(row("order-timeout:1").get("status")).isEqualTo("SENT");
        // 已发送的不会再发
        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void messageIsNotVisibleIfTheBusinessTransactionRollsBack() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            outbox.publish("t", null, "rolled-back", Map.of("a", 1));
            throw new IllegalStateException("业务失败");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox").query(Long.class).single()).isZero();
        assertThat(dispatcher.dispatchDue()).isZero();
    }

    @Test
    void publishingOutsideATransactionIsRejected() {
        assertThatThrownBy(() -> outbox.publish("t", null, "no-tx", Map.of())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void sameMsgKeyIsRegisteredOnlyOnce() {
        Boolean first = tx.execute(s -> outbox.publish("t", null, "dup", Map.of("n", 1)));
        Boolean second = tx.execute(s -> outbox.publish("t", null, "dup", Map.of("n", 2)));

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(sender.sent).singleElement().satisfies(m -> assertThat(m.payload()).contains("1"));
    }

    @Test
    void delayedMessageIsHeldUntilDeliverAt() {
        tx.executeWithoutResult(s -> {
            outbox.publishAt("order-timeout", null, "delayed", Map.of(), now().plusMinutes(15));
            outbox.publish("order-created", null, "immediate", Map.of());
        });

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(sender.sent).extracting(MqMessage::key).containsExactly("immediate");

        clock.advanceSeconds(15 * 60 - 1);
        assertThat(dispatcher.dispatchDue()).as("差 1 秒，还没到期").isZero();

        clock.advanceSeconds(1);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(sender.sent).extracting(MqMessage::key).containsExactly("immediate", "delayed");
        assertThat(row("delayed").get("status")).isEqualTo("SENT");
    }

    @Test
    void failedDeliveryIsRetriedWithBackoffAndDoesNotBlockOtherMessages() {
        tx.executeWithoutResult(s -> outbox.publish("t", null, "retry-me", Map.of()));
        sender.failing = true;

        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(row("retry-me")).containsEntry("status", "PENDING").containsEntry("retry_count", 1);

        sender.failing = false;
        tx.executeWithoutResult(s -> outbox.publish("t", null, "other", Map.of()));
        // 退避期内（2 秒）不重试，但别的消息照常投递
        clock.advanceSeconds(1);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(sender.sent).extracting(MqMessage::key).containsExactly("other");

        clock.advanceSeconds(1);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(row("retry-me")).containsEntry("status", "SENT").containsEntry("retry_count", 1);
    }

    @Test
    void messageIsMarkedFailedAfterMaxRetriesAndNoLongerPicked() {
        tx.executeWithoutResult(s -> outbox.publish("t", null, "poison", Map.of()));
        sender.failing = true;

        int attempts = 0;
        for (int i = 0; i < 40 && !"FAILED".equals(row("poison").get("status")); i++) {
            clock.advanceSeconds(301);
            dispatcher.dispatchDue();
            attempts++;
        }

        // 默认最多重试 12 次：第 1 次投递 + 12 次重试
        assertThat(attempts).isEqualTo(13);
        assertThat(row("poison")).containsEntry("status", "FAILED").containsEntry("retry_count", 13);
        sender.failing = false;
        clock.advanceSeconds(3600);
        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void twoDispatchersRunningConcurrentlyNeverSendTheSameMessageTwice() throws Exception {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 20; i++) {
                outbox.publish("t", null, "c-" + i, Map.of());
            }
        });
        sender.hold = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(dispatcher::dispatchDue);
            // 第一个投递器已经锁住这批行，并卡在发送第一条上
            assertThat(sender.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            Future<Integer> second = executor.submit(dispatcher::dispatchDue);
            assertThat(second.get(10, java.util.concurrent.TimeUnit.SECONDS)).as("被锁住的行直接跳过，不等待").isZero();
            sender.hold.countDown();
            assertThat(first.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(20);
        } finally {
            sender.hold.countDown();
            executor.shutdownNow();
        }

        assertThat(sender.sent).hasSize(20).extracting(MqMessage::key).doesNotHaveDuplicates();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE status = 'SENT'").query(Long.class).single()).isEqualTo(20);
    }
}
