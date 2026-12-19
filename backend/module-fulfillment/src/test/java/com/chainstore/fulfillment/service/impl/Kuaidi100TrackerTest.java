package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.config.Kuaidi100Properties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 客户端发出的请求（路径、表单字段、签名）和对各种响应的处理。用本机的 HTTP 桩扮演快递 100。 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class Kuaidi100TrackerTest {

    private static final String CUSTOMER = "TESTCUSTOMER0123456789ABCDEF0123";
    private static final String KEY = "testKey123456789";
    private static final String SALT = "callback-salt-0123456789";
    private static final String CALLBACK = "http://backend:8080/api/callback/v1/logistics/kuaidi100";

    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;
    private Kuaidi100Tracker tracker;

    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private final AtomicReference<String> requestContentType = new AtomicReference<>();
    private final AtomicReference<Map<String, String>> requestForm = new AtomicReference<>();
    private volatile int responseStatus;
    private volatile String responseBody;

    @BeforeEach
    void startStub() throws IOException {
        responseStatus = 200;
        responseBody = "{}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            requestContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            Map<String, String> form = new LinkedHashMap<>();
            for (String pair : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    form.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
            requestForm.set(form);
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        tracker = new Kuaidi100Tracker(new Kuaidi100Properties("http://127.0.0.1:" + server.getAddress().getPort() + "/",
                CUSTOMER, KEY, CALLBACK, SALT, Duration.ofSeconds(3)), json);
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void subscribePostsTheFormDescribedByTheProtocol() {
        responseBody = "{\"result\":true,\"returnCode\":\"200\",\"message\":\"提交成功\"}";

        tracker.subscribe(new TrackSubscription("shunfeng", "SF1234567890", "13800001234"));

        assertThat(requestPath.get()).isEqualTo("/poll");
        assertThat(requestContentType.get()).startsWith("application/x-www-form-urlencoded");
        assertThat(requestForm.get()).containsOnlyKeys("schema", "param");
        assertThat(requestForm.get().get("schema")).isEqualTo("json");
        JsonNode param = json.readTree(requestForm.get().get("param"));
        assertThat(param.get("company").asString()).isEqualTo("shunfeng");
        assertThat(param.get("number").asString()).isEqualTo("SF1234567890");
        assertThat(param.get("key").asString()).isEqualTo(KEY);
        assertThat(param.get("parameters").get("callbackurl").asString()).isEqualTo(CALLBACK);
        assertThat(param.get("parameters").get("salt").asString()).isEqualTo(SALT);
        assertThat(param.get("parameters").get("resultv2").asString()).isEqualTo("4");
        assertThat(param.get("parameters").get("phone").asString()).isEqualTo("13800001234");
    }

    @Test
    void subscribeOmitsPhoneWhenNotGiven() {
        responseBody = "{\"result\":true,\"returnCode\":\"200\",\"message\":\"提交成功\"}";

        tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null));

        assertThat(json.readTree(requestForm.get().get("param")).get("parameters").has("phone")).isFalse();
    }

    @Test
    void duplicateSubscriptionCountsAsSuccess() {
        responseBody = "{\"result\":false,\"returnCode\":\"501\",\"message\":\"重复订阅\"}";

        tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null));
    }

    @Test
    void subscribeFailuresCarryTheReturnCode() {
        responseBody = "{\"result\":false,\"returnCode\":\"600\",\"message\":\"您不是合法的订阅者（授权Key出错）\"}";
        assertThatThrownBy(() -> tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null)))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> {
                    assertThat(e.returnCode()).isEqualTo("600");
                    assertThat(e.getMessage()).contains("600").doesNotContain(KEY).doesNotContain(SALT);
                });

        // result 不是 true 就不算成功，即使 returnCode 是 200
        responseBody = "{\"result\":false,\"returnCode\":\"200\",\"message\":\"?\"}";
        assertThatThrownBy(() -> tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null)))
                .isInstanceOf(LogisticsTrackException.class);
        responseBody = "{\"returnCode\":\"701\"}";
        assertThatThrownBy(() -> tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null)))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> assertThat(e.returnCode()).isEqualTo("701"));
    }

    @Test
    void queryPostsASignedFormAndParsesTheResult() {
        responseBody = """
                {"message":"ok","nu":"YT1234567890","ischeck":"1","com":"yuantong","status":"200","state":"301","condition":"F00",
                 "data":[
                  {"time":"2026-12-15 12:00:00","ftime":"2026-12-15 12:00:00","context":"已签收","status":"本人签收","statusCode":"301","areaName":"上海,上海市,浦东新区"},
                  {"time":"2026-12-15 08:00:00","ftime":"2026-12-15 08:00:00","context":"已揽收","status":"揽收","statusCode":"1","areaName":"广东,深圳市,南山区"}]}
                """;

        Optional<TrackResult> result = tracker.query("yuantong", "YT1234567890", null);

        assertThat(requestPath.get()).isEqualTo("/poll/query.do");
        assertThat(requestContentType.get()).startsWith("application/x-www-form-urlencoded");
        Map<String, String> form = requestForm.get();
        assertThat(form).containsOnlyKeys("customer", "sign", "param");
        assertThat(form.get("customer")).isEqualTo(CUSTOMER);
        // sign = MD5(param + key + customer)，32 位大写，对发出去的 param 原文计算
        assertThat(form.get("sign")).matches("[0-9A-F]{32}").isEqualTo(Kuaidi100Signer.md5Upper(form.get("param") + KEY + CUSTOMER));
        JsonNode param = json.readTree(form.get("param"));
        assertThat(param.get("com").asString()).isEqualTo("yuantong");
        assertThat(param.get("num").asString()).isEqualTo("YT1234567890");
        assertThat(param.get("phone").asString()).isEmpty();
        assertThat(param.get("resultv2").asString()).isEqualTo("4");
        assertThat(param.get("order").asString()).isEqualTo("desc");

        assertThat(result).isPresent();
        assertThat(result.get().providerCompanyCode()).isEqualTo("yuantong");
        assertThat(result.get().waybillNo()).isEqualTo("YT1234567890");
        assertThat(result.get().state()).isEqualTo("301");
        assertThat(result.get().basicState()).isEqualTo("3");
        assertThat(result.get().signed()).isTrue();
        assertThat(result.get().nodes()).hasSize(2);
        assertThat(result.get().nodes().get(0).time()).isEqualTo(LocalDateTime.of(2026, 12, 15, 12, 0, 0));
        assertThat(result.get().nodes().get(0).stateCode()).isEqualTo("301");
        assertThat(result.get().nodes().get(0).stateName()).isEqualTo("本人签收");
        assertThat(result.get().nodes().get(0).areaName()).isEqualTo("上海,上海市,浦东新区");
        assertThat(result.get().nodes().get(1).context()).isEqualTo("已揽收");
    }

    @Test
    void querySendsPhoneAndChineseSafely() {
        responseBody = "{\"message\":\"ok\",\"nu\":\"SF1&x=1\",\"ischeck\":\"0\",\"com\":\"shunfeng\",\"state\":\"0\",\"data\":[]}";

        Optional<TrackResult> result = tracker.query("shunfeng", "SF1&x=1 中文", " 1234 ");

        JsonNode param = json.readTree(requestForm.get().get("param"));
        assertThat(param.get("num").asString()).isEqualTo("SF1&x=1 中文");
        assertThat(param.get("phone").asString()).isEqualTo("1234");
        assertThat(result.orElseThrow().nodes()).isEmpty();
    }

    @Test
    void queryWithoutResultIsEmptyAndOtherFailuresThrow() {
        responseBody = "{\"result\":false,\"returnCode\":\"500\",\"message\":\"查询无结果，请隔段时间再查\"}";
        assertThat(tracker.query("yuantong", "YT1234567890", null)).isEmpty();

        responseBody = "{\"result\":false,\"returnCode\":\"503\",\"message\":\"验证签名失败\"}";
        assertThatThrownBy(() -> tracker.query("yuantong", "YT1234567890", null))
                .isInstanceOfSatisfying(LogisticsTrackException.class, e -> {
                    assertThat(e.returnCode()).isEqualTo("503");
                    assertThat(e.getMessage()).contains("验证签名失败").doesNotContain(KEY);
                });

        responseBody = "{\"message\":\"ok\"}";
        assertThatThrownBy(() -> tracker.query("yuantong", "YT1234567890", null)).isInstanceOf(LogisticsTrackException.class);

        assertThatThrownBy(() -> tracker.query(" ", "YT1234567890", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tracker.query("yuantong", null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void httpErrorsBadJsonAndUnreachableServerBecomeTrackExceptions() {
        responseStatus = 502;
        responseBody = "bad gateway";
        assertThatThrownBy(() -> tracker.query("yuantong", "YT1234567890", null))
                .isInstanceOf(LogisticsTrackException.class).hasMessageContaining("HTTP 502");

        responseStatus = 200;
        responseBody = "<html>";
        assertThatThrownBy(() -> tracker.subscribe(new TrackSubscription("yuantong", "YT1234567890", null)))
                .isInstanceOf(LogisticsTrackException.class).hasMessageContaining("JSON");
        responseBody = "[]";
        assertThatThrownBy(() -> tracker.query("yuantong", "YT1234567890", null))
                .isInstanceOf(LogisticsTrackException.class).hasMessageContaining("JSON 对象");

        server.stop(0);
        assertThatThrownBy(() -> tracker.query("yuantong", "YT1234567890", null))
                .isInstanceOf(LogisticsTrackException.class).hasMessageContaining("请求失败");
    }
}
