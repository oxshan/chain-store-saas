package com.chainstore.app.mq;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.mq.MqSender;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

/**
 * 端到端验证 RocketMQ 的 Spring 集成（rocketmq-v5-client-spring-boot-starter）在 Spring Boot 4 下可用：
 * 业务事务里写本地消息表 → 定时投递器发到真实的 RocketMQ 5 → {@code @RocketMQMessageListener} 消费到，
 * 包括立即消息和 {@code deliver_at} 延时消息。
 */
@Import(RocketMqEndToEndTest.Config.class)
class RocketMqEndToEndTest extends IntegrationTest {

    static final String TOPIC = "foundation-e2e";
    static final String GROUP = "foundation-e2e-consumer";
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
                    "{\"rocketMQClusterName\":\"DefaultCluster\",\"grpcServerPort\":" + PROXY_PORT + "}"), "/tmp/proxy.json")
            .withCommand("sh", "-c",
                    "sh mqnamesrv & sleep 3; exec sh mqbroker -n localhost:9876 -c /tmp/broker.conf --enable-proxy -pc /tmp/proxy.json")
            .waitingFor(Wait.forLogMessage(".*rocketmq-proxy startup successfully.*", 1))
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        ROCKETMQ.start();
        try {
            createTopicAndGroup();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 建主题和消费组，并等到 namesrv 里能查到主题路由为止。
     * 代理就绪时 broker 可能还没向 namesrv 注册完，这时建主题会失败或路由还查不到，所以带重试。
     */
    private static void createTopicAndGroup() throws IOException, InterruptedException {
        String last = "";
        for (int attempt = 0; attempt < 60; attempt++) {
            ROCKETMQ.execInContainer("sh", "mqadmin", "updateTopic", "-n", "localhost:9876", "-c", "DefaultCluster",
                    "-t", TOPIC, "-a", "+message.type=NORMAL");
            ROCKETMQ.execInContainer("sh", "mqadmin", "updateSubGroup", "-n", "localhost:9876", "-c", "DefaultCluster", "-g", GROUP);
            var route = ROCKETMQ.execInContainer("sh", "mqadmin", "topicRoute", "-n", "localhost:9876", "-t", TOPIC);
            last = route.getStdout() + route.getStderr();
            if (route.getExitCode() == 0 && route.getStdout().contains("brokerDatas") && route.getStdout().contains("broker-a")) {
                return;
            }
            Thread.sleep(1000);
        }
        throw new IllegalStateException("RocketMQ 主题路由 60 秒内没有就绪: " + last);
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
}
