package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.config.WechatPayProperties;
import com.chainstore.payment.support.TestKeys;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link WechatMockSubMerchantAllocator} 单元测试：用本地 HTTP 服务模拟 {@code POST /mock/v1/sub-merchants}，
 * 验证请求 RSA 签名、响应平台验签、验签失败拒绝、错误码与超时映射以及存量幂等补登记。
 */
@Timeout(60)
class WechatMockSubMerchantAllocatorTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String SP_MCHID = "1900000001";
    private static final String SP_APPID = "wx8888888888888888";
    private static final Instant NOW = Instant.parse("2026-12-16T08:30:00Z");
    private static final TestKeys MERCHANT = TestKeys.generate("merchant");
    private static final TestKeys PLATFORM = TestKeys.generate("platform");
    private static final Pattern AUTH_FIELD = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private record Received(String method, String url, String authorization, Map<String, String> auth, String body) {
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile int responseStatus = 200;
    private volatile String responseBody = "{\"sub_mchid\":\"1912345678\",\"name\":\"orange\",\"create_time\":\"2026-12-16T16:30:00+08:00\"}";
    private volatile TestKeys responseSigner = PLATFORM;
    private volatile String responseSerial = PLATFORM.serial();
    private volatile long responseTimestamp = NOW.getEpochSecond();
    private volatile boolean signResponse = true;
    private volatile String tamperedBody;
    private volatile CountDownLatch responseDelayLatch;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            Map<String, String> auth = new HashMap<>();
            Matcher matcher = AUTH_FIELD.matcher(authorization == null ? "" : authorization);
            while (matcher.find()) {
                auth.put(matcher.group(1), matcher.group(2));
            }
            received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath()
                    + (exchange.getRequestURI().getRawQuery() == null ? "" : "?" + exchange.getRequestURI().getRawQuery()),
                    authorization, auth, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            CountDownLatch latch = responseDelayLatch;
            if (latch != null) {
                try {
                    latch.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            String body = responseBody;
            if (signResponse) {
                String nonce = "resp-nonce-" + received.size();
                exchange.getResponseHeaders().add("Wechatpay-Serial", responseSerial);
                exchange.getResponseHeaders().add("Wechatpay-Timestamp", Long.toString(responseTimestamp));
                exchange.getResponseHeaders().add("Wechatpay-Nonce", nonce);
                exchange.getResponseHeaders().add("Wechatpay-Signature",
                        responseSigner.sign(responseTimestamp + "\n" + nonce + "\n" + body + "\n"));
            }
            byte[] bytes = (tamperedBody != null ? tamperedBody : body).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        CountDownLatch latch = responseDelayLatch;
        if (latch != null) {
            latch.countDown();
        }
        server.stop(0);
    }

    private WechatPayProperties properties(String baseUrl, Duration timeout) {
        return new WechatPayProperties(baseUrl, SP_MCHID, SP_APPID, API_V3_KEY, MERCHANT.privateKeyPem(),
                MERCHANT.certificatePem(), PLATFORM.certificatePem(), timeout, null);
    }

    private WechatMockSubMerchantAllocator allocator() {
        return allocator(Duration.ofSeconds(3));
    }

    private WechatMockSubMerchantAllocator allocator(Duration timeout) {
        return new WechatMockSubMerchantAllocator(
                properties("http://127.0.0.1:" + server.getAddress().getPort() + "/", timeout),
                json, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Received last() {
        return received.get(received.size() - 1);
    }

    private void assertSignedByMerchant(Received request) {
        assertThat(request.authorization()).startsWith("WECHATPAY2-SHA256-RSA2048 ");
        assertThat(request.auth()).containsEntry("mchid", SP_MCHID)
                .containsEntry("serial_no", MERCHANT.serial())
                .containsEntry("timestamp", Long.toString(NOW.getEpochSecond()));
        assertThat(request.auth().get("nonce_str")).hasSize(32);
        String message = request.method() + "\n" + request.url() + "\n" + request.auth().get("timestamp") + "\n"
                + request.auth().get("nonce_str") + "\n" + request.body() + "\n";
        assertThat(MERCHANT.verify(message, request.auth().get("signature"))).as("请求 RSA 签名").isTrue();
    }

    private static void assertBiz(ThrowingCallable call, PaymentErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    // ---- 分配子商户号 ----

    @Test
    void allocateSendsSignedRequestAndReturnsSubMchid() {
        String subMchid = allocator().allocate("orange-shop");

        assertThat(subMchid).isEqualTo("1912345678");
        Received request = last();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.url()).isEqualTo("/mock/v1/sub-merchants");
        assertSignedByMerchant(request);
        JsonNode body = json.readTree(request.body());
        assertThat(body.get("name").asString()).isEqualTo("orange-shop");
        assertThat(body.has("sub_mchid")).isFalse();
    }

    @Test
    void allocateTruncatesOverlongNameTo64Chars() {
        String longCode = "a".repeat(80);

        allocator().allocate(longCode);

        JsonNode body = json.readTree(last().body());
        assertThat(body.get("name").asString()).hasSize(64);
    }

    @Test
    void allocateRejectsBlankShopCode() {
        assertThatThrownBy(() -> allocator().allocate("   ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(received).isEmpty();
    }

    // ---- 存量补登记 ----

    @Test
    void ensureRegisteredSendsSubMchidAndNameIdempotently() {
        responseBody = "{\"sub_mchid\":\"MOCK-orange\",\"name\":\"橙子水果店\",\"create_time\":\"2026-12-16T16:30:00+08:00\"}";
        WechatMockSubMerchantAllocator instance = allocator();

        assertThatCode(() -> instance.ensureRegistered("MOCK-orange", "橙子水果店")).doesNotThrowAnyException();
        assertThatCode(() -> instance.ensureRegistered("MOCK-orange", "橙子水果店")).doesNotThrowAnyException();

        assertThat(received).hasSize(2);
        for (Received req : received) {
            assertThat(req.method()).isEqualTo("POST");
            assertThat(req.url()).isEqualTo("/mock/v1/sub-merchants");
            assertSignedByMerchant(req);
            JsonNode body = json.readTree(req.body());
            assertThat(body.get("sub_mchid").asString()).isEqualTo("MOCK-orange");
            assertThat(body.get("name").asString()).isEqualTo("橙子水果店");
        }
    }

    @Test
    void ensureRegisteredFallsBackToSubMchidWhenNameIsBlank() {
        responseBody = "{\"sub_mchid\":\"MOCK-apple\",\"name\":\"MOCK-apple\",\"create_time\":\"2026-12-16T16:30:00+08:00\"}";

        allocator().ensureRegistered(" MOCK-apple ", "  ");

        JsonNode body = json.readTree(last().body());
        assertThat(body.get("sub_mchid").asString()).isEqualTo("MOCK-apple");
        assertThat(body.get("name").asString()).isEqualTo("MOCK-apple");
    }

    @Test
    void ensureRegisteredRejectsBlankSubMchid() {
        assertThatThrownBy(() -> allocator().ensureRegistered("", "测试店")).isInstanceOf(IllegalArgumentException.class);
        assertThat(received).isEmpty();
    }

    // ---- 响应平台验签失败拒绝 ----

    @Test
    void rejectsUnsignedResponse() {
        signResponse = false;

        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void rejectsResponseWithWrongSerial() {
        responseSerial = MERCHANT.serial();

        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void rejectsResponseOutsideTimestampTolerance() {
        responseTimestamp = NOW.minus(Duration.ofMinutes(6)).getEpochSecond();

        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void rejectsResponseWithInvalidSignatureOrTamperedBody() {
        responseSigner = TestKeys.generate("impostor");
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);

        responseSigner = PLATFORM;
        tamperedBody = "{\"sub_mchid\":\"9999999999\",\"name\":\"orange\"}";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    // ---- 异常应答、错误码、超时与连接失败 ----

    @Test
    void rejectsEmptyOrMalformedResponseBody() {
        responseBody = "";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);

        responseBody = "not-json";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);

        responseBody = "{\"name\":\"orange\"}";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void mapsErrorResponsesToPaymentErrorCodes() {
        signResponse = false;

        responseStatus = 400;
        responseBody = "{\"code\":\"PARAM_ERROR\",\"message\":\"sub_mchid 格式不正确\"}";
        assertBiz(() -> allocator().ensureRegistered("BAD!", "店"), PaymentErrorCode.CHANNEL_REQUEST_REJECTED);

        responseStatus = 401;
        responseBody = "{\"code\":\"SIGN_ERROR\",\"message\":\"签名不正确\"}";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);

        responseStatus = 429;
        responseBody = "{\"code\":\"FREQUENCY_LIMITED\",\"message\":\"频率超限\"}";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);

        responseStatus = 500;
        responseBody = "{\"code\":\"SYSTEM_ERROR\",\"message\":\"内部错误\"}";
        assertBiz(() -> allocator().allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void mapsTimeoutAndConnectionFailureToChannelUnavailable() {
        responseDelayLatch = new CountDownLatch(1);
        assertBiz(() -> allocator(Duration.ofMillis(200)).allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseDelayLatch.countDown();
        responseDelayLatch = null;

        int closedPort = server.getAddress().getPort();
        server.stop(0);
        WechatMockSubMerchantAllocator unreachable = new WechatMockSubMerchantAllocator(
                properties("http://127.0.0.1:" + closedPort, Duration.ofSeconds(1)),
                json, Clock.fixed(NOW, ZoneOffset.UTC));
        assertBiz(() -> unreachable.allocate("orange"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void constructorValidatesRequiredProperties() {
        WechatPayProperties noBaseUrl = new WechatPayProperties("", SP_MCHID, SP_APPID, API_V3_KEY,
                MERCHANT.privateKeyPem(), MERCHANT.certificatePem(), PLATFORM.certificatePem(), null, null);
        assertThatThrownBy(() -> new WechatMockSubMerchantAllocator(noBaseUrl, json, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_BASE_URL");

        WechatPayProperties noSpMchid = new WechatPayProperties("http://127.0.0.1:8091", " ", SP_APPID, API_V3_KEY,
                MERCHANT.privateKeyPem(), MERCHANT.certificatePem(), PLATFORM.certificatePem(), null, null);
        assertThatThrownBy(() -> new WechatMockSubMerchantAllocator(noSpMchid, json, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_SP_MCHID");
    }
}
