package com.chainstore.app.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.app.support.MutableClock;
import com.chainstore.common.mq.MqMessage;
import com.chainstore.common.mq.MqSender;
import com.chainstore.common.mq.OutboxDispatcher;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.notification.enums.NotificationStatus;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.notification.mapper.NotificationLogMapper;
import com.chainstore.common.notification.model.NotificationLog;
import com.chainstore.common.notification.service.NotificationService;
import com.chainstore.common.sms.SmsSendException;
import com.chainstore.common.sms.SmsSender;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * F19 短信通知集成测试：
 * 5 类模板发布与消费、延时通知（取货前 1 小时提醒）、幂等发布与幂等消费（含并发）、失败重试与达到上限记 FAILED、
 * 商户上下文与平台级通知记录隔离。
 */
@Import(NotificationIntegrationTest.Config.class)
class NotificationIntegrationTest extends IntegrationTest {

    static final class RecordingSmsSender implements SmsSender {

        record Sent(String phone, String templateCode, Map<String, String> params) {
        }

        final List<Sent> sent = new CopyOnWriteArrayList<>();
        volatile boolean failing;
        volatile String failMessage = "短信通道超时";

        @Override
        public String provider() {
            return "MOCK";
        }

        @Override
        public String send(String phone, String templateCode, Map<String, String> params) {
            if (failing) {
                throw new SmsSendException(failMessage);
            }
            sent.add(new Sent(phone, templateCode, Map.copyOf(params)));
            return "sms-" + sent.size();
        }
    }

    static final class RecordingMqSender implements MqSender {
        final List<MqMessage> dispatched = new CopyOnWriteArrayList<>();

        @Override
        public void send(MqMessage message) {
            dispatched.add(message);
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
        @Primary
        RecordingSmsSender recordingSmsSender() {
            return new RecordingSmsSender();
        }

        @Bean
        @Primary
        RecordingMqSender recordingMqSender() {
            return new RecordingMqSender();
        }
    }

    @Autowired
    NotificationPublisher publisher;
    @Autowired
    NotificationService notificationService;
    @Autowired
    NotificationLogMapper notificationLogMapper;
    @Autowired
    OutboxDispatcher outboxDispatcher;
    @Autowired
    RecordingMqSender mqSender;
    @Autowired
    RecordingSmsSender smsSender;
    @Autowired
    MutableClock clock;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper jsonMapper;

    @BeforeEach
    void reset() {
        jdbc.sql("DELETE FROM sys_notification_log").update();
        jdbc.sql("DELETE FROM sys_sms_log").update();
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE topic = ?").param(SmsNotificationEvent.TOPIC).update();
        mqSender.dispatched.clear();
        smsSender.sent.clear();
        smsSender.failing = false;
        smsSender.failMessage = "短信通道超时";
        clock.reset();
    }

    private void dispatchAndConsumeAll() {
        outboxDispatcher.dispatchDue();
        List<MqMessage> batch = new ArrayList<>(mqSender.dispatched);
        mqSender.dispatched.clear();
        for (MqMessage msg : batch) {
            assertThat(msg.topic()).isEqualTo(SmsNotificationEvent.TOPIC);
            SmsNotificationEvent event = jsonMapper.readValue(msg.payload(), SmsNotificationEvent.class);
            boolean done = event.getMerchantId() != null
                    ? MerchantContext.callAs(event.getMerchantId(), () -> notificationService.handleSmsEvent(event))
                    : notificationService.handleSmsEvent(event);
            assertThat(done).isTrue();
        }
    }

    @Test
    void allFiveTemplatesPublishThroughOutboxAndDeliverWithMaskedLogs() {
        long merchantA = 9101L;
        long merchantB = 9102L;

        tx.executeWithoutResult(s -> {
            MerchantContext.runAs(merchantA, () -> {
                assertThat(publisher.publish("pickup-paid:ORD-1", "13800001001", SmsTemplate.PICKUP_ORDER_PAID,
                        Map.of("storeName", "静安旗舰店", "pickupTime", "2026-12-16 14:00", "pickupCode", "824190"))).isTrue();
                assertThat(publisher.publish("express-shipped:PKG-1", "13800001002", SmsTemplate.EXPRESS_SHIPPED,
                        Map.of("companyName", "顺丰速运", "waybillNo", "SF99887766"))).isTrue();
                assertThat(publisher.publish("pickup-verified:ORD-1", "13800001003", SmsTemplate.PICKUP_VERIFIED,
                        Map.of("storeName", "静安旗舰店", "verifiedTime", "2026-12-16 14:12"))).isTrue();
            });
            MerchantContext.runAs(merchantB, () -> assertThat(publisher.publish("refund-ok:REF-1", "13800001004",
                    SmsTemplate.REFUND_SUCCEEDED, Map.of("amount", "29.90"))).isTrue());
            // 平台级通知（merchant_id 为空）
            assertThat(publisher.publish("pickup-reminder:ORD-2", "13800001005", SmsTemplate.PICKUP_REMINDER,
                    Map.of("storeName", "徐汇店", "pickupTime", "2026-12-16 16:00", "pickupCode", "654321"))).isTrue();
        });

        dispatchAndConsumeAll();

        assertThat(smsSender.sent).hasSize(5);
        // 通道收到真实明文核销码，模拟服务页面可清晰展示
        assertThat(smsSender.sent).anySatisfy(s -> {
            assertThat(s.phone()).isEqualTo("13800001001");
            assertThat(s.templateCode()).isEqualTo("PICKUP_ORDER_PAID");
            assertThat(s.params()).containsEntry("pickupCode", "824190").containsEntry("storeName", "静安旗舰店");
        });
        assertThat(smsSender.sent).anySatisfy(s -> {
            assertThat(s.phone()).isEqualTo("13800001002");
            assertThat(s.templateCode()).isEqualTo("EXPRESS_SHIPPED");
            assertThat(s.params()).containsEntry("companyName", "顺丰速运").containsEntry("waybillNo", "SF99887766");
        });
        assertThat(smsSender.sent).anySatisfy(s -> {
            assertThat(s.phone()).isEqualTo("13800001003");
            assertThat(s.templateCode()).isEqualTo("PICKUP_VERIFIED");
            assertThat(s.params()).containsEntry("verifiedTime", "2026-12-16 14:12");
        });
        assertThat(smsSender.sent).anySatisfy(s -> {
            assertThat(s.phone()).isEqualTo("13800001004");
            assertThat(s.templateCode()).isEqualTo("REFUND_SUCCEEDED");
            assertThat(s.params()).containsEntry("amount", "29.90");
        });
        assertThat(smsSender.sent).anySatisfy(s -> {
            assertThat(s.phone()).isEqualTo("13800001005");
            assertThat(s.templateCode()).isEqualTo("PICKUP_REMINDER");
            assertThat(s.params()).containsEntry("pickupCode", "654321");
        });

        // sys_notification_log 落库：商户 ID、状态 SENT、核销码脱敏
        NotificationLog paidLog = notificationLogMapper.selectByEventId("pickup-paid:ORD-1");
        assertThat(paidLog).isNotNull();
        assertThat(paidLog.getMerchantId()).isEqualTo(merchantA);
        assertThat(paidLog.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(paidLog.getRetryCount()).isZero();
        assertThat(paidLog.getFailReason()).isNull();
        assertThat(paidLog.getParams()).contains("静安旗舰店").contains(SmsTemplate.MASK).doesNotContain("824190");

        NotificationLog refundLog = notificationLogMapper.selectByEventId("refund-ok:REF-1");
        assertThat(refundLog.getMerchantId()).isEqualTo(merchantB);
        assertThat(refundLog.getStatus()).isEqualTo(NotificationStatus.SENT);

        NotificationLog platformLog = notificationLogMapper.selectByEventId("pickup-reminder:ORD-2");
        assertThat(platformLog.getMerchantId()).isNull();
        assertThat(platformLog.getStatus()).isEqualTo(NotificationStatus.SENT);

        // sys_sms_log 中核销码已脱敏
        String smsContent = jdbc.sql("SELECT content_masked FROM sys_sms_log WHERE phone = ?")
                .param("13800001001").query(String.class).single();
        assertThat(smsContent).contains(SmsTemplate.MASK).doesNotContain("824190");
    }

    @Test
    void delayedPickupReminderIsHeldUntilDeliverAtThenDelivered() {
        LocalDateTime deliverAt = LocalDateTime.now(clock).plusHours(1);
        tx.executeWithoutResult(s -> MerchantContext.runAs(9101L, () ->
                assertThat(publisher.publishAt("remind-delay:ORD-9", "13800002001", SmsTemplate.PICKUP_REMINDER,
                        Map.of("storeName", "静安店", "pickupTime", "15:00", "pickupCode", "112233"), deliverAt)).isTrue()));

        assertThat(outboxDispatcher.dispatchDue()).isZero();
        assertThat(mqSender.dispatched).isEmpty();

        clock.advance(Duration.ofSeconds(3599));
        assertThat(outboxDispatcher.dispatchDue()).isZero();

        clock.advance(Duration.ofSeconds(2));
        dispatchAndConsumeAll();

        assertThat(smsSender.sent).singleElement().satisfies(s -> {
            assertThat(s.phone()).isEqualTo("13800002001");
            assertThat(s.templateCode()).isEqualTo("PICKUP_REMINDER");
            assertThat(s.params()).containsEntry("pickupCode", "112233");
        });
        assertThat(notificationLogMapper.selectByEventId("remind-delay:ORD-9").getStatus())
                .isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void duplicatePublishAndDuplicateConsumeSendSmsOnlyOnce() {
        Boolean first = tx.execute(s -> MerchantContext.callAs(9101L, () ->
                publisher.publish("dup-evt:1", "13800003001", SmsTemplate.REFUND_SUCCEEDED, Map.of("amount", "10.00"))));
        Boolean second = tx.execute(s -> MerchantContext.callAs(9101L, () ->
                publisher.publish("dup-evt:1", "13800003001", SmsTemplate.REFUND_SUCCEEDED, Map.of("amount", "10.00"))));

        assertThat(first).isTrue();
        assertThat(second).isFalse();

        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("dup-evt:1")
                .merchantId(9101L)
                .receiverPhone("13800003001")
                .templateCode(SmsTemplate.REFUND_SUCCEEDED.code())
                .params(Map.of("amount", "10.00"))
                .build();

        assertThat(notificationService.handleSmsEvent(event)).isTrue();
        assertThat(notificationService.handleSmsEvent(event)).isTrue();
        assertThat(notificationService.handleSmsEvent(event)).isTrue();

        assertThat(smsSender.sent).hasSize(1);
        assertThat(notificationLogMapper.selectByEventId("dup-evt:1").getStatus()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void concurrentDuplicateDeliveriesSendSmsOnlyOnce() throws Exception {
        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("concurrent-evt:1")
                .merchantId(9101L)
                .receiverPhone("13800003002")
                .templateCode(SmsTemplate.EXPRESS_SHIPPED.code())
                .params(Map.of("companyName", "中通", "waybillNo", "ZTO12345"))
                .build();

        int threads = 4;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return notificationService.handleSmsEvent(event);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Boolean> future : futures) {
                assertThat(future.get(15, TimeUnit.SECONDS)).isTrue();
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(smsSender.sent).hasSize(1);
        assertThat(notificationLogMapper.selectByEventId("concurrent-evt:1").getStatus())
                .isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void failedSendRetriesUntilMaxRetriesThenMarksFailedAndStopsRetrying() {
        smsSender.failing = true;
        smsSender.failMessage = "网关 503";
        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("fail-evt:1")
                .merchantId(9101L)
                .receiverPhone("13800004001")
                .templateCode(SmsTemplate.REFUND_SUCCEEDED.code())
                .params(Map.of("amount", "50.00"))
                .build();

        // 第 1 次失败：RETRYING，返回 false 触发 RocketMQ 重试
        assertThat(notificationService.handleSmsEvent(event)).isFalse();
        NotificationLog after1 = notificationLogMapper.selectByEventId("fail-evt:1");
        assertThat(after1.getStatus()).isEqualTo(NotificationStatus.RETRYING);
        assertThat(after1.getRetryCount()).isEqualTo(1);
        assertThat(after1.getFailReason()).isEqualTo("网关 503");

        // 第 2 次失败：RETRYING，返回 false
        assertThat(notificationService.handleSmsEvent(event)).isFalse();
        NotificationLog after2 = notificationLogMapper.selectByEventId("fail-evt:1");
        assertThat(after2.getStatus()).isEqualTo(NotificationStatus.RETRYING);
        assertThat(after2.getRetryCount()).isEqualTo(2);

        // 第 3 次失败（达到默认上限 3）：标记 FAILED，返回 true 停止重试
        assertThat(notificationService.handleSmsEvent(event)).isTrue();
        NotificationLog after3 = notificationLogMapper.selectByEventId("fail-evt:1");
        assertThat(after3.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(after3.getRetryCount()).isEqualTo(3);
        assertThat(after3.getFailReason()).isEqualTo("网关 503");

        // 通道恢复后再次投递同一已 FAILED 事件，直接幂等跳过不再发送
        smsSender.failing = false;
        assertThat(notificationService.handleSmsEvent(event)).isTrue();
        assertThat(smsSender.sent).isEmpty();
    }

    @Test
    void transientFailureRecoversOnSubsequentRetry() {
        SmsNotificationEvent event = SmsNotificationEvent.builder()
                .eventId("recover-evt:1")
                .merchantId(9101L)
                .receiverPhone("13800004002")
                .templateCode(SmsTemplate.PICKUP_VERIFIED.code())
                .params(Map.of("storeName", "浦东店", "verifiedTime", "2026-12-16 15:00"))
                .build();

        smsSender.failing = true;
        assertThat(notificationService.handleSmsEvent(event)).isFalse();
        assertThat(notificationLogMapper.selectByEventId("recover-evt:1").getStatus())
                .isEqualTo(NotificationStatus.RETRYING);

        smsSender.failing = false;
        assertThat(notificationService.handleSmsEvent(event)).isTrue();
        NotificationLog recovered = notificationLogMapper.selectByEventId("recover-evt:1");
        assertThat(recovered.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(recovered.getRetryCount()).isEqualTo(1);
        assertThat(recovered.getFailReason()).isNull();
        assertThat(smsSender.sent).hasSize(1);
    }

    @Test
    void publishingOutsideTransactionIsRejected() {
        assertThatThrownBy(() -> publisher.publish("no-tx:1", "13800005001", SmsTemplate.REFUND_SUCCEEDED,
                Map.of("amount", "1.00")))
                .isInstanceOf(IllegalStateException.class);
    }
}
