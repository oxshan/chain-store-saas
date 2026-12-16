package com.chainstore.app.mq;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.mq.MqSender;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.fulfillment.mq.ShipmentCreatedConsumer;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.mq.OrderPaidConsumer;
import com.chainstore.order.mq.OrderUnpaidTimeoutConsumer;
import com.chainstore.order.mq.ShipmentSignedConsumer;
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
            ShipmentCreatedConsumer.GROUP,
            ShipmentSignedConsumer.GROUP,
            SmsNotificationEvent.CONSUMER_GROUP);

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
        updateBatch("updateTopicList", TOPICS.stream().map(topic -> Map.of(
                "topicName", topic, "readQueueNums", 8, "writeQueueNums", 8,
                "attributes", Map.of("+message.type", "NORMAL"))).toList());
        updateBatch("updateSubGroupList", GROUPS.stream().map(group -> Map.of("groupName", group)).toList());
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        do {
            var routes = ROCKETMQ.execInContainer("timeout", "15", "sh", "mqadmin", "topicList", "-n", "localhost:9876", "-c");
            var registered = routes.getStdout().lines().map(line -> line.split("\\s+"))
                    .filter(fields -> fields.length >= 2 && fields[0].equals("DefaultCluster"))
                    .map(fields -> fields[1]).toList();
            if (routes.getExitCode() == 0 && registered.containsAll(TOPICS)) {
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

    @Test
    void allConfiguredConsumersAreRunning(@Autowired List<DefaultListenerContainer> containers) {
        assertThat(containers).allMatch(DefaultListenerContainer::isRunning);
        assertThat(containers).extracting(DefaultListenerContainer::getTopic).containsExactlyInAnyOrderElementsOf(TOPICS);
        assertThat(containers).extracting(DefaultListenerContainer::getConsumerGroup).containsExactlyInAnyOrderElementsOf(GROUPS);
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
}
