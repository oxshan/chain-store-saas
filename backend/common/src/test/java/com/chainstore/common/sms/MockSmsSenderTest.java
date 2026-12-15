package com.chainstore.common.sms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 用一个本地 HTTP 服务扮演短信模拟服务，验证请求格式、签名和各种响应的处理。 */
class MockSmsSenderTest {

    private static final String SECRET = "unit-test-secret-0123456789";
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    private record Received(String path, Map<String, String> headers, byte[] body) {
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<Received> received = new AtomicReference<>();
    private HttpServer server;
    private volatile int responseStatus = 200;
    private volatile String responseBody = "{\"messageId\":\"m-1\"}";

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            Map<String, String> headers = new java.util.HashMap<>();
            for (String name : new String[] {"X-App-Key", "X-Timestamp", "X-Nonce", "X-Signature", "Content-Type"}) {
                headers.put(name, exchange.getRequestHeaders().getFirst(name));
            }
            received.set(new Received(exchange.getRequestURI().getPath(), headers, exchange.getRequestBody().readAllBytes()));
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private MockSmsSender sender(String baseUrl) {
        return new MockSmsSender(new SmsProperties.Mock(baseUrl, "chain-store", SECRET, Duration.ofSeconds(3)),
                json, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void postsSignedJsonAndReturnsTheMessageId() {
        String messageId = sender(baseUrl() + "/").send("13800138000", "LOGIN_CODE", Map.of("code", "246810"));

        assertThat(messageId).isEqualTo("m-1");
        Received request = received.get();
        assertThat(request.path()).isEqualTo("/sms/send");
        assertThat(request.headers().get("Content-Type")).isEqualTo("application/json");
        assertThat(request.headers().get("X-App-Key")).isEqualTo("chain-store");
        assertThat(request.headers().get("X-Timestamp")).isEqualTo(Long.toString(NOW.toEpochMilli()));
        assertThat(request.headers().get("X-Nonce")).isNotBlank();
        // 签名覆盖 appKey、时间戳、nonce 和请求体原文
        assertThat(request.headers().get("X-Signature")).isEqualTo(MockSmsSender.sign(SECRET, "chain-store",
                request.headers().get("X-Timestamp"), request.headers().get("X-Nonce"), request.body()));

        JsonNode body = json.readTree(request.body());
        assertThat(body.get("phone").asString()).isEqualTo("13800138000");
        assertThat(body.get("templateCode").asString()).isEqualTo("LOGIN_CODE");
        assertThat(body.get("params").get("code").asString()).isEqualTo("246810");
    }

    @Test
    void signatureMatchesAnIndependentlyComputedValue() {
        // printf 'app\n1\nn\nbody' | openssl dgst -sha256 -hmac 'k'  —— 与 mock-services/sms 的校验端用同一个向量
        assertThat(MockSmsSender.sign("k", "app", "1", "n", "body".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("5744a23d8746cbc1910a637819f3831ccce11f51d4d35e95d0cac8f01868354d");
    }

    @Test
    void eachRequestUsesAFreshNonce() {
        MockSmsSender sender = sender(baseUrl());
        sender.send("13800138000", "LOGIN_CODE", Map.of());
        String first = received.get().headers().get("X-Nonce");
        sender.send("13800138000", "LOGIN_CODE", Map.of());

        assertThat(received.get().headers().get("X-Nonce")).isNotEqualTo(first);
    }

    @Test
    void nonOkResponsesBecomeSmsSendExceptionWithoutLeakingParams() {
        responseStatus = 401;
        responseBody = "{\"code\":\"SIGNATURE_INVALID\",\"message\":\"签名不正确\"}";

        assertThatThrownBy(() -> sender(baseUrl()).send("13800138000", "LOGIN_CODE", Map.of("code", "246810")))
                .isInstanceOf(SmsSendException.class)
                .hasMessageContaining("HTTP 401")
                .hasMessageContaining("SIGNATURE_INVALID")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("246810").doesNotContain("13800138000"));
    }

    @Test
    void malformedOrIncompleteResponsesBecomeSmsSendException() {
        responseBody = "<html>oops</html>";
        assertThatThrownBy(() -> sender(baseUrl()).send("13800138000", "LOGIN_CODE", Map.of()))
                .isInstanceOf(SmsSendException.class);

        responseBody = "{\"messageId\":\"\"}";
        assertThatThrownBy(() -> sender(baseUrl()).send("13800138000", "LOGIN_CODE", Map.of()))
                .isInstanceOf(SmsSendException.class).hasMessageContaining("messageId");
    }

    @Test
    void unreachableServiceBecomesSmsSendException() {
        String url = baseUrl();
        server.stop(0);

        assertThatThrownBy(() -> sender(url).send("13800138000", "LOGIN_CODE", Map.of()))
                .isInstanceOf(SmsSendException.class);
    }

    @Test
    void configurationIsValidatedAtConstruction() {
        Clock clock = Clock.systemUTC();
        assertThatThrownBy(() -> new MockSmsSender(null, json, clock)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MockSmsSender(new SmsProperties.Mock(" ", "k", SECRET, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("base-url");
        assertThatThrownBy(() -> new MockSmsSender(new SmsProperties.Mock("http://x", "", SECRET, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("app-key");
        assertThatThrownBy(() -> new MockSmsSender(new SmsProperties.Mock("http://x", "k", "short", null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("app-secret");
        assertThatThrownBy(() -> new MockSmsSender(new SmsProperties.Mock("http://x", "k", null, null), json, clock))
                .isInstanceOf(IllegalStateException.class);
        assertThat(new SmsProperties(null, null).provider()).isEqualTo("mock");
        assertThat(new SmsProperties(" Mock ", null).provider()).isEqualTo("mock");
    }
}
