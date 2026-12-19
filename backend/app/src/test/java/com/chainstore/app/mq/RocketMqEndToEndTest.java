package com.chainstore.app.mq;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.mq.MqSender;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.fulfillment.mq.ShipmentCreatedConsumer;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mq.OrderPaidConsumer;
import com.chainstore.order.mq.OrderPaidPointsConsumer;
import com.chainstore.order.mq.OrderUnpaidTimeoutConsumer;
import com.chainstore.order.mq.ShipmentSignedConsumer;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundEarnedPointsService;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.apache.rocketmq.client.support.DefaultListenerContainer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import tools.jackson.databind.json.JsonMapper;

/**
 * 端到端验证 RocketMQ 的 Spring 集成（rocketmq-v5-client-spring-boot-starter）在 Spring Boot 4 下可用：
 * 业务事务里写本地消息表 → 定时投递器发到真实的 RocketMQ 5 → {@code @RocketMQMessageListener} 消费到，
 * 包括立即消息和 {@code deliver_at} 延时消息。
 */
@Import(RocketMqEndToEndTest.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RocketMqEndToEndTest extends IntegrationTest {

    static final String TOPIC = "foundation-e2e";
    static final String GROUP = "foundation-e2e-consumer";
    /**
     * 应用里业务监听器订阅的主题和消费组（与 deploy/docker-compose.yml 的 rocketmq-init 一致）。
     * 开启 MQ 后这些监听器都会启动，RocketMQ 5 要求主题预先存在，所以这里一并建好。
     */
    static final List<String> TOPICS = List.of(
            TOPIC,
            CustomerLoggedInShop.TOPIC,
            "product-sync",
            OrderUnpaidTimeoutEvent.TOPIC,
            OrderPaidEvent.TOPIC,
            ShipmentCreatedEvent.TOPIC,
            ShipmentSignedEvent.TOPIC,
            SmsNotificationEvent.TOPIC);
    static final List<String> GROUPS = List.of(
            GROUP,
            "member-customer-logged-in-shop",
            "product-sync",
            OrderUnpaidTimeoutConsumer.GROUP,
            OrderPaidConsumer.GROUP,
            OrderPaidPointsConsumer.GROUP,
            ShipmentCreatedConsumer.GROUP,
            ShipmentSignedConsumer.GROUP,
            SmsNotificationEvent.CONSUMER_GROUP);
    /** 每个监听器精确对应的 (topic, consumerGroup) 订阅关系；同一主题可由多个独立消费组订阅（如 order-paid）。 */
    static final List<Map.Entry<String, String>> SUBSCRIPTIONS = List.of(
            Map.entry(TOPIC, GROUP),
            Map.entry(CustomerLoggedInShop.TOPIC, "member-customer-logged-in-shop"),
            Map.entry("product-sync", "product-sync"),
            Map.entry(OrderUnpaidTimeoutEvent.TOPIC, OrderUnpaidTimeoutConsumer.GROUP),
            Map.entry(OrderPaidEvent.TOPIC, OrderPaidConsumer.GROUP),
            Map.entry(OrderPaidEvent.TOPIC, OrderPaidPointsConsumer.GROUP),
            Map.entry(ShipmentCreatedEvent.TOPIC, ShipmentCreatedConsumer.GROUP),
            Map.entry(ShipmentSignedEvent.TOPIC, ShipmentSignedConsumer.GROUP),
            Map.entry(SmsNotificationEvent.TOPIC, SmsNotificationEvent.CONSUMER_GROUP));

    static final int PROXY_PORT = freePort();

    /**
     * 单容器跑 namesrv + broker + proxy。客户端会按代理返回的地址回连，所以容器内外用同一个端口，
     * 并把 broker 对外地址声明为 127.0.0.1。
     */
    @SuppressWarnings({"resource", "deprecation"})
    static final GenericContainer<?> ROCKETMQ = new FixedHostPortGenericContainer<>("apache/rocketmq:5.5.0")
            .withFixedExposedPort(PROXY_PORT, PROXY_PORT)
            .withCopyToContainer(Transferable.of(
                    "brokerClusterName=DefaultCluster\nbrokerName=broker-a\nbrokerId=0\nbrokerIP1=127.0.0.1\n"), "/tmp/broker.conf")
            .withCopyToContainer(Transferable.of(
                    """
                    {
                      "rocketMQClusterName": "DefaultCluster",
                      "grpcServerPort": %d,
                      "grpcClientConsumerMinLongPollingTimeoutMillis": 1000,
                      "grpcClientConsumerMaxLongPollingTimeoutMillis": 2000
                    }
                    """.formatted(PROXY_PORT)), "/tmp/proxy.json")
            .withCommand("sh", "-c",
                    "sh mqnamesrv & sleep 3; exec sh mqbroker -n localhost:9876 -c /tmp/broker.conf --enable-proxy -pc /tmp/proxy.json")
            .waitingFor(Wait.forLogMessage(".*rocketmq-proxy startup successfully.*", 1))
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        ROCKETMQ.start();
        try {
            createTopicAndGroup();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void createTopicAndGroup() throws IOException, InterruptedException {
        List<String> distinctTopics = TOPICS.stream().distinct().toList();
        updateBatch("updateTopicList", distinctTopics.stream().map(topic -> Map.of(
                "topicName", topic, "readQueueNums", 8, "writeQueueNums", 8,
                "attributes", Map.of("+message.type", "NORMAL"))).toList());
        updateBatch("updateSubGroupList", GROUPS.stream().distinct().map(group -> Map.of("groupName", group)).toList());
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        do {
            var routes = ROCKETMQ.execInContainer("timeout", "15", "sh", "mqadmin", "topicList", "-n", "localhost:9876", "-c");
            var registered = routes.getStdout().lines().map(line -> line.split("\\s+"))
                    .filter(fields -> fields.length >= 2 && fields[0].equals("DefaultCluster"))
                    .map(fields -> fields[1]).toList();
            if (routes.getExitCode() == 0 && registered.containsAll(distinctTopics)) {
                return;
            }
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("RocketMQ 主题路由未就绪: " + routes.getStdout() + routes.getStderr());
            }
            Thread.sleep(1000);
        } while (true);
    }

    private static void updateBatch(String command, List<?> configs) throws IOException, InterruptedException {
        String file = "/tmp/" + command + ".json";
        ROCKETMQ.copyFileToContainer(Transferable.of(new JsonMapper().writeValueAsBytes(configs)), file);
        var result = ROCKETMQ.execInContainer("timeout", "30", "sh", "mqadmin", command,
                "-n", "localhost:9876", "-b", "127.0.0.1:10911", "-f", file);
        if (result.getExitCode() != 0 || !result.getStdout().contains("success")) {
            throw new IllegalStateException(command + " 失败: " + result.getStdout() + result.getStderr());
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void rocketMq(DynamicPropertyRegistry registry) {
        // 动态属性注册得比 MqEnvironmentPostProcessor 晚，这里直接设置官方 starter 的键
        registry.add("rocketmq.producer.endpoints", () -> "127.0.0.1:" + PROXY_PORT);
        registry.add("rocketmq.push-consumer.endpoints", () -> "127.0.0.1:" + PROXY_PORT);
        registry.add("chainstore.mq.enabled", () -> "true");
        registry.add("chainstore.outbox.enabled", () -> "true");
        registry.add("chainstore.outbox.poll-interval", () -> "200ms");
    }

    /** 记录消费到的消息：msgKey → 收到时间与内容。 */
    @RocketMQMessageListener(topic = TOPIC, consumerGroup = GROUP, tag = "*")
    static class Listener implements RocketMQListener {
        final Map<String, Long> receivedAt = new ConcurrentHashMap<>();
        final Map<String, String> bodies = new ConcurrentHashMap<>();
        final Map<String, String> tags = new ConcurrentHashMap<>();

        @Override
        public ConsumeResult consume(MessageView message) {
            for (String key : message.getKeys()) {
                bodies.put(key, StandardCharsets.UTF_8.decode(message.getBody()).toString());
                tags.put(key, message.getTag().orElse(""));
                receivedAt.putIfAbsent(key, System.currentTimeMillis());
            }
            return ConsumeResult.SUCCESS;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        Listener foundationE2eListener() {
            return new Listener();
        }
    }

    @Autowired
    MqOutbox outbox;
    @Autowired
    MqSender sender;
    @Autowired
    Listener listener;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    SnowflakeIdGenerator ids;
    @Autowired
    OrderNoGenerator numbers;
    @Autowired
    MemberApi members;
    @Autowired
    PointsApi points;
    @Autowired
    OrderPayApi orderPayApi;
    @Autowired
    AfterSaleApplyService afterSaleApplyService;
    @Autowired
    AfterSaleMapper afterSaleMapper;
    @Autowired
    OrderAfterSaleService orderAfterSaleService;
    @Autowired
    RefundEarnedPointsService refundEarnedPointsService;

    @Test
    void allConfiguredConsumersAreRunning(@Autowired List<DefaultListenerContainer> containers) {
        assertThat(containers).allMatch(DefaultListenerContainer::isRunning);
        assertThat(containers)
                .extracting(container -> Map.entry(container.getTopic(), container.getConsumerGroup()))
                .containsExactlyInAnyOrderElementsOf(SUBSCRIPTIONS);
        assertThat(containers)
                .extracting(DefaultListenerContainer::getConsumerGroup)
                .containsExactlyInAnyOrderElementsOf(GROUPS);
    }

    @Test
    void outboxMessagesReachARealRocketMqConsumerIncludingDelayedOnes() {
        assertThat(sender.getClass().getSimpleName()).isEqualTo("RocketMqSender");
        String run = Long.toString(System.nanoTime());
        String immediate = "e2e-now-" + run;
        String delayed = "e2e-later-" + run;
        long publishedAt = System.currentTimeMillis();

        tx.executeWithoutResult(s -> {
            outbox.publish(TOPIC, "created", immediate, Map.of("orderNo", "202612151630050001"));
            outbox.publishAt(TOPIC, "timeout", delayed, Map.of("orderNo", "202612151630050002"),
                    LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).plusSeconds(6));
        });

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> listener.receivedAt.containsKey(immediate));
        assertThat(listener.bodies.get(immediate)).contains("202612151630050001");
        assertThat(listener.tags.get(immediate)).isEqualTo("created");
        assertThat(listener.receivedAt).as("延时消息还没到期，不应提前收到").doesNotContainKey(delayed);

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> listener.receivedAt.containsKey(delayed));
        assertThat(listener.receivedAt.get(delayed) - publishedAt).as("延时消息不早于 deliver_at").isGreaterThanOrEqualTo(5_500);
        assertThat(listener.tags.get(delayed)).isEqualTo("timeout");

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.sql("SELECT status FROM sys_mq_outbox WHERE msg_key IN (?, ?)").params(immediate, delayed)
                        .query(String.class).list()).containsExactly("SENT", "SENT"));
    }

    /** F8：F4 的登录事件经本地消息表 → 真实 RocketMQ → 会员模块的监听器，顾客自动成为该商户的会员。 */
    @Test
    void customerLoginEventMakesTheCustomerAMemberThroughRealRocketMq() {
        long merchantId = 8401L;
        long customerId = 84_000_000L + System.nanoTime() % 1_000_000;
        ensureMerchant(merchantId);

        MerchantContext.runAs(merchantId, () -> tx.executeWithoutResult(s -> outbox.publish(CustomerLoggedInShop.TOPIC, null,
                CustomerLoggedInShop.TOPIC + ":e2e-" + customerId, new CustomerLoggedInShop(customerId, merchantId))));

        Awaitility.await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE merchant_id = ? AND customer_id = ?")
                        .params(merchantId, customerId).query(Long.class).single()).isEqualTo(1));
    }

    /**
     * F8 / F15：真实订单支付（OrderPayApi#markPaid）→ sys_mq_outbox → OutboxRelay → 真实 RocketMQ order-paid
     * → OrderPaidPointsConsumer（独立消费组 order-paid-points）自动发放购物赠分，
     * 且重复投递严格幂等、后续退款结算（RefundEarnedPointsService#revoke）可读取原赠分流水正常扣回。
     */
    @Test
    void orderPaidEventAwardsPointsThroughRealRocketMqIdempotentlyAndEnablesRefundRevoke() {
        long merchantId = ids.nextId();
        long customerId = 84_500_000L + System.nanoTime() % 1_000_000;
        long locationId = 8402L;
        ensureMerchant(merchantId);
        long memberId = MerchantContext.callAs(merchantId, () -> members.ensureMember(customerId));

        long payId = ids.nextId();
        long shopId = ids.nextId();
        long itemId = ids.nextId();
        String payOrderNo = numbers.next();
        long payAmount = 12345L;
        LocalDateTime paidAt = LocalDateTime.of(2026, 12, 18, 15, 30, 0);

        insertOrderRow(merchantId, payId, payOrderNo, "PAY", null, null, customerId, memberId, locationId, payAmount);
        insertOrderRow(merchantId, shopId, numbers.next(), "SHOP", payId, payId, customerId, memberId, locationId, payAmount);
        insertOrderRow(merchantId, itemId, numbers.next(), "ITEM", shopId, payId, customerId, memberId, locationId, payAmount);

        MerchantContext.runAs(merchantId, () -> tx.executeWithoutResult(status ->
                orderPayApi.markPaid(payId, paidAt, numbers.next())));

        String outboxKey = "order-paid:" + payOrderNo;
        Awaitility.await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            assertThat(jdbc.sql("SELECT status FROM sys_mq_outbox WHERE merchant_id = ? AND msg_key = ?")
                    .params(merchantId, outboxKey).query(String.class).single()).isEqualTo("SENT");
            assertThat(jdbc.sql("""
                    SELECT change_points, balance_after FROM mbr_points_ledger
                    WHERE merchant_id = ? AND member_id = ? AND biz_type = 'EARN' AND biz_no = ?
                    """).params(merchantId, memberId, payOrderNo).query().listOfRows())
                    .hasSize(1)
                    .first()
                    .satisfies(row -> {
                        assertThat(row.get("change_points")).isEqualTo(123);
                        assertThat(row.get("balance_after")).isEqualTo(123);
                    });
        });

        assertThat(MerchantContext.callAs(merchantId, () -> points.findOriginalEarnedPoints(memberId, payOrderNo)))
                .hasValue(123);
        assertThat(jdbc.sql("SELECT points_balance, total_paid_amount, order_count FROM mbr_member WHERE id = ?")
                .param(memberId).query().singleRow())
                .containsEntry("points_balance", 123)
                .containsEntry("total_paid_amount", payAmount)
                .containsEntry("order_count", 1);

        // 模拟 RocketMQ 至少一次重复投递：再次发送同一笔 order-paid 事件，确认严格幂等不重复加分。
        String duplicateKey = "order-paid-dup:" + payOrderNo;
        OrderPaidEvent duplicateEvent = new OrderPaidEvent(merchantId, payId, payOrderNo, paidAt);
        MerchantContext.runAs(merchantId, () -> tx.executeWithoutResult(status ->
                outbox.publish(OrderPaidEvent.TOPIC, null, duplicateKey, duplicateEvent)));

        Awaitility.await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                assertThat(jdbc.sql("SELECT status FROM sys_mq_outbox WHERE merchant_id = ? AND msg_key = ?")
                        .params(merchantId, duplicateKey).query(String.class).single()).isEqualTo("SENT"));

        Awaitility.await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(4)).untilAsserted(() -> {
            assertThat(jdbc.sql("""
                    SELECT COUNT(*) FROM mbr_points_ledger
                    WHERE merchant_id = ? AND member_id = ? AND biz_type = 'EARN' AND biz_no = ?
                    """).params(merchantId, memberId, payOrderNo).query(Integer.class).single()).isEqualTo(1);
            assertThat(jdbc.sql("SELECT points_balance, order_count FROM mbr_member WHERE id = ?")
                    .param(memberId).query().singleRow())
                    .containsEntry("points_balance", 123)
                    .containsEntry("order_count", 1);
        });

        // 后续退款结算通过 RefundEarnedPointsService#revoke 正常读取上述原 EARN 流水并扣回全额赠分。
        TransactionTemplate readCommittedTx = new TransactionTemplate(tx.getTransactionManager());
        readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        long afterSaleId = MerchantContext.callAs(merchantId, () -> readCommittedTx.execute(status -> {
            var applied = afterSaleApplyService.apply(shopId, customerId, AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(itemId, 2)), "端到端退款扣回原赠分", null);
            long saleId = applied.getAfterSaleId();
            assertThat(afterSaleMapper.markRefunded(saleId, shopId, locationId, paidAt.plusHours(1), null)).isOne();
            orderAfterSaleService.synchronize(shopId, locationId, customerId);
            int revoked = refundEarnedPointsService.revoke(shopId, locationId, customerId, saleId);
            assertThat(revoked).isEqualTo(123);
            return saleId;
        }));

        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(memberId).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT change_points, balance_after FROM mbr_points_ledger
                WHERE merchant_id = ? AND member_id = ? AND biz_type = 'EARN_REVOKE' AND biz_no = ?
                """).params(merchantId, memberId, "AFTER_SALE:" + afterSaleId).query().singleRow())
                .containsEntry("change_points", -123)
                .containsEntry("balance_after", 0);
    }

    private void insertOrderRow(long merchantId, long id, String orderNo, String level, Long parentId, Long payId,
                                long customerId, long memberId, long locationId, long payAmount) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'EXPRESS', 2, ?, 100, 0, 0, 0, ?,
                        'CREATED', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchantId, orderNo, level, parentId, payId,
                customerId, memberId, locationId, payAmount + 100, payAmount).update();
    }
}
