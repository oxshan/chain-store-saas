package com.chainstore.app.logistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.TrackMonitorStatus;
import com.chainstore.fulfillment.api.TrackPush;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackStates;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100Properties;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100PushParser;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100Tracker;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * 后端的物流轨迹客户端对接真实的物流模拟服务（用 {@code mock-services/Dockerfile} 构建镜像并启动）：
 * 订阅 → 模拟服务按节奏自动推进并推送全量轨迹 → 验签、解析 → 实时查询的结果与推送一致；
 * 手动推进到拒签；签名不对的推送被识别为无效。
 *
 * <p>回调地址是本测试起的一个 HTTP 接收器，做的事和 F16 的回调接口一样：用 {@link Kuaidi100PushParser} 验签解析后应答。
 */
@Timeout(value = 10, unit = TimeUnit.MINUTES)
class LogisticsMockEndToEndTest extends IntegrationTest {

    private static final String CUSTOMER = "E2ECUSTOMER0123456789ABCDEF01234";
    private static final String KEY = "e2eKey0123456789";
    private static final String SALT = "e2e-callback-salt-0123456789";
    /** 模拟服务自动推进每一步的间隔。 */
    private static final Duration STEP = Duration.ofSeconds(2);
    private static final int MOCK_PORT = 8093;

    private static final CallbackReceiver RECEIVER = new CallbackReceiver();
    private static final Network NETWORK = Network.newNetwork();

    @SuppressWarnings("resource")
    private static final MySQLContainer MOCK_MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_logistics")
            .withNetwork(NETWORK)
            .withNetworkAliases("mock-mysql")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @SuppressWarnings("resource")
    private static final GenericContainer<?> MOCK = new GenericContainer<>(
            // 固定镜像名且不在退出时删除：本机重复跑测试时复用 Docker 的构建缓存
            new ImageFromDockerfile("chain-store-test/mock-logistics", false)
                    .withDockerfile(mockServicesDir().resolve("Dockerfile"))
                    .withBuildArg("SERVICE", "logistics"))
            .withNetwork(NETWORK)
            .withExposedPorts(MOCK_PORT)
            .withEnv("PORT", Integer.toString(MOCK_PORT))
            .withEnv("MYSQL_HOST", "mock-mysql")
            .withEnv("MYSQL_DATABASE", "mock_logistics")
            .withEnv("MYSQL_USER", MOCK_MYSQL.getUsername())
            .withEnv("MYSQL_PASSWORD", MOCK_MYSQL.getPassword())
            .withEnv("KUAIDI100_CUSTOMER", CUSTOMER)
            .withEnv("KUAIDI100_KEY", KEY)
            .withEnv("LOGISTICS_MOCK_ADVANCE_INTERVAL", STEP.toSeconds() + "s")
            .withEnv("TZ", "Asia/Shanghai")
            .waitingFor(Wait.forHttp("/actuator/health").forPort(MOCK_PORT).forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        // 让容器里的模拟服务能访问到本机的回调接收器（必须在容器启动之前）
        Testcontainers.exposeHostPorts(RECEIVER.port());
        MOCK_MYSQL.start();
        MOCK.start();
    }

    @DynamicPropertySource
    static void logisticsProperties(DynamicPropertyRegistry registry) {
        registry.add("chainstore.logistics.kuaidi100.base-url", LogisticsMockEndToEndTest::mockUrl);
        registry.add("chainstore.logistics.kuaidi100.customer", () -> CUSTOMER);
        registry.add("chainstore.logistics.kuaidi100.key", () -> KEY);
        registry.add("chainstore.logistics.kuaidi100.callback-url", RECEIVER::urlFromContainer);
        registry.add("chainstore.logistics.kuaidi100.callback-salt", () -> SALT);
    }

    @AfterAll
    static void stopReceiver() {
        RECEIVER.close();
    }

    @Autowired
    LogisticsTracker tracker;
    @Autowired
    Kuaidi100PushParser parser;
    @Autowired
    JsonMapper json;

    @Test
    void subscribedWaybillIsPushedStepByStepAndRealTimeQueryMatchesTheLastPush() {
        RECEIVER.parser = parser;
        String waybillNo = "SFE2E0000001";

        tracker.subscribe(new TrackSubscription("shunfeng", waybillNo, "13800001234"));

        // 订阅后先推一次当前轨迹（揽收），之后每个间隔推进一步并推送全量轨迹，直到签收
        Awaitility.await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(200))
                .until(() -> RECEIVER.pushesFor(waybillNo).size() >= 5);
        List<Received> pushes = RECEIVER.pushesFor(waybillNo);
        assertThat(pushes).hasSize(5);
        String[] states = {"1", "0", "1001", "5", "301"};
        for (int i = 0; i < pushes.size(); i++) {
            TrackPush push = pushes.get(i).push();
            assertThat(push.signatureValid()).as("第 %d 次推送的签名", i + 1).isTrue();
            assertThat(push.usable()).isTrue();
            assertThat(push.result().providerCompanyCode()).isEqualTo("shunfeng");
            assertThat(push.result().waybillNo()).isEqualTo(waybillNo);
            assertThat(push.result().state()).isEqualTo(states[i]);
            // 全量轨迹，最新在前
            assertThat(push.result().nodes()).hasSize(i + 1);
            assertThat(push.result().nodes().getFirst().stateCode()).isEqualTo(states[i]);
            assertThat(push.result().nodes().getLast().stateCode()).isEqualTo("1");
            assertThat(push.result().nodes().getLast().stateName()).isEqualTo("揽收");
            assertThat(push.result().nodes().getLast().areaName()).isEqualTo("广东,深圳市,南山区");
            boolean last = i == pushes.size() - 1;
            assertThat(push.monitorStatus()).isEqualTo(last ? TrackMonitorStatus.SHUTDOWN : TrackMonitorStatus.POLLING);
            assertThat(push.result().signed()).isEqualTo(last);
            // 后一次推送包含前一次的全部轨迹
            if (i > 0) {
                assertThat(push.result().nodes().subList(1, i + 1)).isEqualTo(pushes.get(i - 1).push().result().nodes());
            }
        }
        assertThat(pushes.getLast().push().result().basicState()).isEqualTo(TrackStates.SIGNED);
        // 轨迹时间递增（最新在前）
        List<TrackResult> lastResult = List.of(pushes.getLast().push().result());
        assertThat(lastResult.getFirst().nodes()).extracting(n -> n.time())
                .isSortedAccordingTo((a, b) -> b.compareTo(a)).doesNotHaveDuplicates();
        // 按节奏：相邻两次推进之间隔了大约一个间隔（留出调度误差），不是一口气推完
        for (int i = 2; i < pushes.size(); i++) {
            long gap = pushes.get(i).receivedAtMillis() - pushes.get(i - 1).receivedAtMillis();
            assertThat(gap).as("第 %d、%d 次推送的间隔", i, i + 1).isBetween(STEP.toMillis() - 1000, STEP.toMillis() + 5000);
        }

        // 实时查询的结果与最后一次推送一致
        Optional<TrackResult> queried = tracker.query("shunfeng", waybillNo, "13800001234");
        assertThat(queried).contains(pushes.getLast().push().result());

        // 签收后不再推送
        Awaitility.await().during(STEP.multipliedBy(2)).atMost(STEP.multipliedBy(4))
                .until(() -> RECEIVER.pushesFor(waybillNo).size() == 5);

        // 同样的推送，用另一个 salt 验签：识别为无效
        Kuaidi100PushParser otherSalt = new Kuaidi100PushParser(new Kuaidi100Properties(mockUrl(), CUSTOMER, KEY,
                RECEIVER.urlFromContainer(), "another-salt-0123456789", null), json);
        Received sample = pushes.getLast();
        assertThat(otherSalt.parse(sample.param(), sample.sign()).signatureValid()).isFalse();
        // 内容被改、签名不变：无效
        assertThat(parser.parse(sample.param().replace(waybillNo, "SFE2E0000009"), sample.sign()).signatureValid()).isFalse();
        assertThat(parser.parse(sample.param(), sample.sign()).signatureValid()).isTrue();
    }

    @Test
    void duplicateSubscribeIsFineAndManualAdvanceToRejectedIsPushed() throws Exception {
        RECEIVER.parser = parser;
        String waybillNo = "YTE2E0000002";

        tracker.subscribe(new TrackSubscription("yuantong", waybillNo, null));
        // 还在监控中再订阅：模拟服务返回「重复订阅」，客户端当作成功
        tracker.subscribe(new TrackSubscription("yuantong", waybillNo, null));
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> !RECEIVER.pushesFor(waybillNo).isEmpty());

        // 在模拟服务上手动推进到「拒签」（网页上的操作走的是同一个逻辑）
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(mockUrl() + "/api/waybills/yuantong/" + waybillNo + "/advance?state=14"))
                        .timeout(Duration.ofSeconds(20)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isEqualTo(200);

        Awaitility.await().atMost(Duration.ofSeconds(30))
                .until(() -> RECEIVER.pushesFor(waybillNo).stream().anyMatch(r -> TrackStates.REJECTED.equals(r.push().result().state())));
        TrackPush rejected = RECEIVER.pushesFor(waybillNo).getLast().push();
        assertThat(rejected.usable()).isTrue();
        assertThat(rejected.monitorStatus()).isEqualTo(TrackMonitorStatus.SHUTDOWN);
        assertThat(rejected.result().state()).isEqualTo("14");
        assertThat(rejected.result().basicState()).isEqualTo(TrackStates.RETURN_SIGNED);
        assertThat(rejected.result().signed()).isFalse();
        assertThat(rejected.result().nodes().getFirst().stateName()).isEqualTo("拒签");
        assertThat(tracker.query("yuantong", waybillNo, null)).contains(rejected.result());
    }

    @Test
    void queryOfAnUnknownWaybillReturnsOneCollectedTraceAndBadCredentialsAreRejected() {
        Optional<TrackResult> result = tracker.query("zhongtong", "ZTE2E0000003", null);

        assertThat(result).isPresent();
        assertThat(result.get().state()).isEqualTo(TrackStates.COLLECTED);
        assertThat(result.get().signed()).isFalse();
        assertThat(result.get().nodes()).hasSize(1);
        assertThat(result.get().nodes().getFirst().stateName()).isEqualTo("揽收");

        // key 不对：订阅被拒（600），实时查询验签失败（503）
        Kuaidi100Tracker wrongKey = new Kuaidi100Tracker(new Kuaidi100Properties(mockUrl(), CUSTOMER, "wrongKey00000000",
                RECEIVER.urlFromContainer(), SALT, Duration.ofSeconds(10)), json);
        assertThatThrownBy(() -> wrongKey.subscribe(new TrackSubscription("zhongtong", "ZTE2E0000004", null)))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> assertThat(e.returnCode()).isEqualTo("600"));
        assertThatThrownBy(() -> wrongKey.query("zhongtong", "ZTE2E0000004", null))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> assertThat(e.returnCode()).isEqualTo("503"));
        // 公司编码不合法
        assertThatThrownBy(() -> tracker.subscribe(new TrackSubscription("ZhongTong", "ZTE2E0000004", null)))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> assertThat(e.returnCode()).isEqualTo("700"));
    }

    private static String mockUrl() {
        return "http://" + MOCK.getHost() + ":" + MOCK.getMappedPort(MOCK_PORT);
    }

    /** 测试从 backend/app 或 backend 目录运行都能找到仓库里的 mock-services。 */
    private static Path mockServicesDir() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("mock-services");
            if (Files.isRegularFile(candidate.resolve("Dockerfile"))) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("找不到 mock-services 目录");
    }

    record Received(String param, String sign, TrackPush push, long receivedAtMillis) {
    }

    /** 扮演后端的物流回调接口：验签、解析、应答。 */
    static final class CallbackReceiver implements AutoCloseable {

        private final HttpServer server;
        private final List<Received> received = new CopyOnWriteArrayList<>();
        volatile Kuaidi100PushParser parser;

        CallbackReceiver() {
            try {
                server = HttpServer.create(new InetSocketAddress(0), 0);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            server.createContext("/api/callback/v1/logistics/kuaidi100", exchange -> {
                String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> fields = new HashMap<>();
                for (String pair : form.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        fields.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                    }
                }
                Kuaidi100PushParser current = parser;
                TrackPush push = current == null ? null : current.parse(fields.get("param"), fields.get("sign"));
                boolean ok = push != null && push.usable();
                if (ok) {
                    received.add(new Received(fields.get("param"), fields.get("sign"), push, System.currentTimeMillis()));
                }
                byte[] body = (ok ? Kuaidi100PushParser.SUCCESS_RESPONSE : Kuaidi100PushParser.FAILURE_RESPONSE)
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        String urlFromContainer() {
            return "http://host.testcontainers.internal:" + port() + "/api/callback/v1/logistics/kuaidi100";
        }

        List<Received> pushesFor(String waybillNo) {
            return received.stream().filter(r -> waybillNo.equals(r.push().result().waybillNo())).toList();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
