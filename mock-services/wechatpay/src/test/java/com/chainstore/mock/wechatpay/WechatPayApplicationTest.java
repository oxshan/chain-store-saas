package com.chainstore.mock.wechatpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.mock.wechatpay.convert.WechatPayConvert;
import com.chainstore.mock.wechatpay.enums.PayResult;
import com.chainstore.mock.wechatpay.service.NotificationService;
import com.chainstore.mock.wechatpay.service.PayService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 真实 MySQL（Testcontainers）上的完整流程。测试自己扮演"商户后端"：用商户私钥给请求签名、
 * 起一个本地 HTTP 服务接收回调，用平台证书验签、用 APIv3 密钥解密。
 */
@SpringBootTest(properties = {
    "mock-wechatpay.sp-mchid=" + WechatPayApplicationTest.SP_MCHID,
    "mock-wechatpay.api-v3-key=" + WechatPayApplicationTest.API_V3_KEY,
    "mock-wechatpay.public-url=http://pay.test",
    // 后台任务关掉，测试里手动触发，结果才确定
    "mock-wechatpay.callback.scheduler-enabled=false",
    "mock-wechatpay.callback.timeout=2s",
    "mock-wechatpay.callback.retry-intervals=15s,15s,30s",
    "mock-wechatpay.refund-delay=0s"
})
@AutoConfigureMockMvc
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WechatPayApplicationTest {

    static final String SP_MCHID = "1900000001";
    static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String SP_APPID = "wx8888888888888888";
    private static final TestKeys PLATFORM = TestKeys.generate("mock platform");
    private static final TestKeys MERCHANT = TestKeys.generate("mock merchant");
    private static final MutableClock CLOCK = new MutableClock();

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_wechatpay")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    static {
        MYSQL.start();
    }

    /** 本地 HTTP 服务收到的一次回调。 */
    private record Callback(String path, Map<String, String> headers, String body) {
    }

    private static final List<Callback> CALLBACKS = new CopyOnWriteArrayList<>();
    private static volatile int callbackStatus = 200;
    private static HttpServer receiver;

    @DynamicPropertySource
    static void keys(DynamicPropertyRegistry registry) {
        registry.add("mock-wechatpay.platform-private-key", PLATFORM::privateKeyPem);
        registry.add("mock-wechatpay.platform-certificate", PLATFORM::certificatePem);
        // 商户证书用 Base64 形式，顺便覆盖 .env 里的写法
        registry.add("mock-wechatpay.merchant-certificate",
                () -> Base64.getEncoder().encodeToString(MERCHANT.certificatePem().getBytes(StandardCharsets.UTF_8)));
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }

    @BeforeAll
    static void startReceiver() throws Exception {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/", exchange -> {
            Map<String, String> headers = new java.util.HashMap<>();
            for (String name : List.of("Wechatpay-Serial", "Wechatpay-Timestamp", "Wechatpay-Nonce", "Wechatpay-Signature",
                    "Wechatpay-Signature-Type", "Content-Type")) {
                headers.put(name, exchange.getRequestHeaders().getFirst(name));
            }
            CALLBACKS.add(new Callback(exchange.getRequestURI().getPath(), headers,
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            int status = callbackStatus;
            if (status == 204) {
                exchange.sendResponseHeaders(204, -1);
            } else {
                byte[] body = (status == 200 ? "" : "{\"code\":\"FAIL\",\"message\":\"失败\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                if (body.length > 0) {
                    exchange.getResponseBody().write(body);
                }
            }
            exchange.close();
        });
        receiver.start();
    }

    @AfterAll
    static void stopReceiver() {
        receiver.stop(0);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    NotificationService notifications;
    @Autowired
    PayService payService;

    private String subMchid;
    private String otherSubMchid;

    @BeforeEach
    void setUp() throws Exception {
        for (String table : List.of("notify_attempt", "notification", "pay_refund", "pay_order", "sub_merchant")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        CALLBACKS.clear();
        callbackStatus = 200;
        subMchid = createSubMerchant("{\"name\":\"橙子水果店\"}");
        otherSubMchid = createSubMerchant("{\"name\":\"苹果水果店\"}");
    }

    // ---- 扮演商户后端 ----

    private String notifyUrl(String path) {
        return "http://127.0.0.1:" + receiver.getAddress().getPort() + path;
    }

    /** 按官方规则签名：方法\nURL\n时间戳\n随机串\n报文主体\n */
    private MockHttpServletRequestBuilder signed(String method, String url, String body) {
        return signed(method, url, body, MERCHANT, SP_MCHID, MERCHANT.serial(), CLOCK.instant().getEpochSecond());
    }

    private MockHttpServletRequestBuilder signed(String method, String url, String body, TestKeys key, String mchid, String serial,
            long timestamp) {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = key.sign(method + "\n" + url + "\n" + timestamp + "\n" + nonce + "\n" + (body == null ? "" : body) + "\n");
        MockHttpServletRequestBuilder request = "GET".equals(method) ? get(URI.create(url)) : post(URI.create(url));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8));
        }
        return request.accept(MediaType.APPLICATION_JSON).header("Authorization", "WECHATPAY2-SHA256-RSA2048 mchid=\"" + mchid
                + "\",nonce_str=\"" + nonce + "\",signature=\"" + signature + "\",timestamp=\"" + timestamp + "\",serial_no=\"" + serial + "\"");
    }

    /** 发请求，并像真实商户那样验证应答签名。 */
    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(body).isEqualTo(expectedStatus);
        assertThat(response.getHeader("Wechatpay-Serial")).isEqualTo(PLATFORM.serial());
        assertThat(PLATFORM.verify(response.getHeader("Wechatpay-Timestamp") + "\n" + response.getHeader("Wechatpay-Nonce") + "\n" + body + "\n",
                response.getHeader("Wechatpay-Signature"))).as("应答签名").isTrue();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private String createSubMerchant(String body) throws Exception {
        return call(signed("POST", "/mock/v1/sub-merchants", body), 200).get("sub_mchid").asString();
    }

    private String h5Body(String sub, String outTradeNo, long total, String notifyUrl) {
        return "{\"sp_appid\":\"" + SP_APPID + "\",\"sp_mchid\":\"" + SP_MCHID + "\",\"sub_mchid\":\"" + sub + "\","
                + "\"description\":\"橙子 5 斤\",\"out_trade_no\":\"" + outTradeNo + "\",\"attach\":\"shop=orange\","
                + "\"notify_url\":\"" + notifyUrl + "\",\"amount\":{\"total\":" + total + ",\"currency\":\"CNY\"},"
                + "\"scene_info\":{\"payer_client_ip\":\"203.0.113.9\",\"h5_info\":{\"type\":\"Wap\"}}}";
    }

    /** H5 下单，返回 prepay_id。 */
    private String placeOrder(String outTradeNo, long total) throws Exception {
        JsonNode response = call(signed("POST", "/v3/pay/partner/transactions/h5", h5Body(subMchid, outTradeNo, total, notifyUrl("/pay"))), 200);
        String h5Url = response.get("h5_url").asString();
        assertThat(h5Url).startsWith("http://pay.test/cashier?prepay_id=wx");
        return h5Url.substring(h5Url.indexOf('=') + 1);
    }

    private void payAtCashier(String prepayId) throws Exception {
        mvc.perform(post("/cashier/pay").param("prepay_id", prepayId)).andExpect(status().isOk())
                .andExpect(content().string(containsString("支付成功")));
    }

    private JsonNode queryOrder(String sub, String outTradeNo) throws Exception {
        return call(signed("GET", "/v3/pay/partner/transactions/out-trade-no/" + outTradeNo + "?sp_mchid=" + SP_MCHID + "&sub_mchid=" + sub, null), 200);
    }

    private String refundBody(String outTradeNo, String outRefundNo, long refund, long total) {
        return "{\"sub_mchid\":\"" + subMchid + "\",\"out_trade_no\":\"" + outTradeNo + "\",\"out_refund_no\":\"" + outRefundNo + "\","
                + "\"reason\":\"不想要了\",\"notify_url\":\"" + notifyUrl("/refund") + "\","
                + "\"amount\":{\"refund\":" + refund + ",\"total\":" + total + ",\"currency\":\"CNY\"}}";
    }

    /** 像真实商户那样处理回调：验签（平台证书）+ 解密（APIv3 密钥）。 */
    private JsonNode verifyAndDecrypt(Callback callback) throws Exception {
        assertThat(callback.headers().get("Wechatpay-Serial")).isEqualTo(PLATFORM.serial());
        assertThat(callback.headers().get("Wechatpay-Signature-Type")).isEqualTo("WECHATPAY2-SHA256-RSA2048");
        assertThat(PLATFORM.verify(callback.headers().get("Wechatpay-Timestamp") + "\n" + callback.headers().get("Wechatpay-Nonce") + "\n"
                + callback.body() + "\n", callback.headers().get("Wechatpay-Signature"))).as("回调签名").isTrue();
        JsonNode resource = json.readTree(callback.body()).get("resource");
        assertThat(resource.get("algorithm").asString()).isEqualTo("AEAD_AES_256_GCM");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(API_V3_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, resource.get("nonce").asString().getBytes(StandardCharsets.UTF_8)));
        cipher.updateAAD(resource.get("associated_data").asString().getBytes(StandardCharsets.UTF_8));
        return json.readTree(cipher.doFinal(Base64.getDecoder().decode(resource.get("ciphertext").asString())));
    }

    private long count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    private String notificationStatus() {
        return jdbc.sql("SELECT status FROM notification").query(String.class).single();
    }

    // ---- 测试 ----

    @Test
    void healthCheckIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void h5OrderPaidAtTheCashierSendsASignedEncryptedCallbackAndQueryAgrees() throws Exception {
        String prepayId = placeOrder("PAY20261215000001", 12_345);

        JsonNode unpaid = queryOrder(subMchid, "PAY20261215000001");
        assertThat(unpaid.get("trade_state").asString()).isEqualTo("NOTPAY");
        assertThat(unpaid.get("trade_type").asString()).isEqualTo("MWEB");
        assertThat(unpaid.get("amount").get("total").asLong()).isEqualTo(12_345);
        assertThat(unpaid.has("transaction_id")).isFalse();

        // 收银台显示商户名、金额、订单号
        mvc.perform(get("/cashier").param("prepay_id", prepayId)).andExpect(status().isOk())
                .andExpect(content().string(containsString("橙子水果店")))
                .andExpect(content().string(containsString("123.45")))
                .andExpect(content().string(containsString("PAY20261215000001")))
                .andExpect(content().string(containsString("支付成功")))
                .andExpect(content().string(containsString("支付失败")))
                .andExpect(content().string(containsString("取消支付")));

        payAtCashier(prepayId);
        assertThat(CALLBACKS).as("回调由后台任务推送，不在点击时同步发").isEmpty();
        assertThat(notifications.deliverDue()).isEqualTo(1);

        assertThat(CALLBACKS).hasSize(1);
        Callback callback = CALLBACKS.get(0);
        assertThat(callback.path()).isEqualTo("/pay");
        JsonNode envelope = json.readTree(callback.body());
        assertThat(envelope.get("event_type").asString()).isEqualTo("TRANSACTION.SUCCESS");
        assertThat(envelope.get("resource_type").asString()).isEqualTo("encrypt-resource");
        assertThat(envelope.get("summary").asString()).isEqualTo("支付成功");
        assertThat(envelope.get("id").asString()).hasSize(36);
        assertThat(envelope.get("resource").get("original_type").asString()).isEqualTo("transaction");
        assertThat(callback.body()).doesNotContain("PAY20261215000001");

        JsonNode transaction = verifyAndDecrypt(callback);
        assertThat(transaction.get("sp_mchid").asString()).isEqualTo(SP_MCHID);
        assertThat(transaction.get("sp_appid").asString()).isEqualTo(SP_APPID);
        assertThat(transaction.get("sub_mchid").asString()).isEqualTo(subMchid);
        assertThat(transaction.get("out_trade_no").asString()).isEqualTo("PAY20261215000001");
        assertThat(transaction.get("trade_type").asString()).isEqualTo("MWEB");
        assertThat(transaction.get("trade_state").asString()).isEqualTo("SUCCESS");
        assertThat(transaction.get("attach").asString()).isEqualTo("shop=orange");
        assertThat(transaction.get("amount").get("total").asLong()).isEqualTo(12_345);
        assertThat(transaction.get("amount").get("payer_total").asLong()).isEqualTo(12_345);
        assertThat(transaction.get("amount").get("currency").asString()).isEqualTo("CNY");
        assertThat(transaction.get("success_time").asString()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+08:00");
        assertThat(transaction.get("payer").get("sp_openid").asString()).isNotBlank();
        String transactionId = transaction.get("transaction_id").asString();
        assertThat(transactionId).matches("4200\\d{24}");

        // 查单与回调一致
        JsonNode paid = queryOrder(subMchid, "PAY20261215000001");
        assertThat(paid.get("trade_state").asString()).isEqualTo("SUCCESS");
        assertThat(paid.get("transaction_id").asString()).isEqualTo(transactionId);
        assertThat(paid.get("success_time").asString()).isEqualTo(transaction.get("success_time").asString());
        assertThat(paid.get("amount").get("payer_total").asLong()).isEqualTo(12_345);

        // 对方应答了 200：不再推送
        assertThat(notificationStatus()).isEqualTo("SUCCESS");
        CLOCK.advance(Duration.ofHours(1));
        assertThat(notifications.deliverDue()).isZero();
        assertThat(CALLBACKS).hasSize(1);
    }

    @Test
    void tamperedCallbackFailsVerificationOrDecryption() throws Exception {
        payAtCashier(placeOrder("PAY20261215000002", 100));
        notifications.deliverDue();
        Callback callback = CALLBACKS.get(0);
        String signedText = callback.headers().get("Wechatpay-Timestamp") + "\n" + callback.headers().get("Wechatpay-Nonce") + "\n";
        String signature = callback.headers().get("Wechatpay-Signature");

        // 报文主体被改 → 验签失败
        assertThat(PLATFORM.verify(signedText + callback.body().replace("TRANSACTION.SUCCESS", "TRANSACTION.FAILED") + "\n", signature)).isFalse();
        // 签名被改 → 验签失败；用别人的证书验 → 失败
        char first = signature.charAt(0);
        assertThat(PLATFORM.verify(signedText + callback.body() + "\n", (first == 'A' ? 'B' : 'A') + signature.substring(1))).isFalse();
        assertThat(MERCHANT.verify(signedText + callback.body() + "\n", signature)).isFalse();
        // 密文被改 → 解密失败
        JsonNode resource = json.readTree(callback.body()).get("resource");
        byte[] ciphertext = Base64.getDecoder().decode(resource.get("ciphertext").asString());
        ciphertext[0] ^= 1;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(API_V3_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, resource.get("nonce").asString().getBytes(StandardCharsets.UTF_8)));
        cipher.updateAAD(resource.get("associated_data").asString().getBytes(StandardCharsets.UTF_8));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cipher.doFinal(ciphertext))
                .isInstanceOf(javax.crypto.AEADBadTagException.class);
    }

    @Test
    void rejectsUnsignedWronglySignedExpiredOrTamperedRequests() throws Exception {
        String url = "/v3/pay/partner/transactions/h5";
        String body = h5Body(subMchid, "PAY20261215000003", 100, notifyUrl("/pay"));
        long now = CLOCK.instant().getEpochSecond();

        // 没有 Authorization、认证类型不对
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_ERROR"));
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).header("Authorization", "Bearer abc"))
                .andExpect(status().isUnauthorized());
        // 别人的私钥、商户号不对、证书序列号不对
        call(signed("POST", url, body, PLATFORM, SP_MCHID, MERCHANT.serial(), now), 401);
        call(signed("POST", url, body, MERCHANT, "1900000002", MERCHANT.serial(), now), 401);
        call(signed("POST", url, body, MERCHANT, SP_MCHID, "ABCDEF", now), 401);
        // 时间戳超出 5 分钟（重放）
        assertThat(call(signed("POST", url, body, MERCHANT, SP_MCHID, MERCHANT.serial(), now - 301), 401).get("message").asString())
                .isEqualTo("时间戳已过期");
        call(signed("POST", url, body, MERCHANT, SP_MCHID, MERCHANT.serial(), now + 301), 401);
        // 签名后请求体被改
        mvc.perform(signed("POST", url, body).content(body.replace("\"total\":100", "\"total\":1")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("签名错误"));
        // 签名后 query 被改（查单）
        String queryUrl = "/v3/pay/partner/transactions/out-trade-no/PAY20261215000003?sp_mchid=" + SP_MCHID + "&sub_mchid=";
        String nonce = "n1";
        String signature = MERCHANT.sign("GET\n" + queryUrl + subMchid + "\n" + now + "\n" + nonce + "\n\n");
        mvc.perform(get(URI.create(queryUrl + otherSubMchid)).header("Authorization", "WECHATPAY2-SHA256-RSA2048 mchid=\"" + SP_MCHID
                        + "\",nonce_str=\"" + nonce + "\",signature=\"" + signature + "\",timestamp=\"" + now + "\",serial_no=\"" + MERCHANT.serial() + "\""))
                .andExpect(status().isUnauthorized());

        assertThat(count("pay_order")).isZero();
        // 边界内的时间戳可以通过
        call(signed("POST", url, body, MERCHANT, SP_MCHID, MERCHANT.serial(), now - 299), 200);
    }

    @Test
    void orderParametersAreValidatedLikeTheRealApi() throws Exception {
        String url = "/v3/pay/partner/transactions/h5";
        String good = h5Body(subMchid, "PAY20261215000004", 100, notifyUrl("/pay"));

        assertThat(call(signed("POST", url, "not json"), 400).get("code").asString()).isEqualTo("PARAM_ERROR");
        assertThat(call(signed("POST", url, "[]"), 400).get("code").asString()).isEqualTo("PARAM_ERROR");
        assertThat(call(signed("POST", url, good.replace("\"total\":100", "\"total\":0")), 400).get("message").asString())
                .isEqualTo("amount.total 必须大于 0");
        call(signed("POST", url, good.replace("\"total\":100", "\"total\":-5")), 400);
        call(signed("POST", url, good.replace("\"total\":100", "\"total\":1.5")), 400);
        call(signed("POST", url, good.replace("\"total\":100", "\"total\":\"100\"")), 400);
        call(signed("POST", url, good.replace("\"currency\":\"CNY\"", "\"currency\":\"USD\"")), 400);
        assertThat(call(signed("POST", url, good.replace("PAY20261215000004", "短")), 400).get("message").asString()).contains("out_trade_no");
        assertThat(call(signed("POST", url, good.replace("\"description\":\"橙子 5 斤\",", "")), 400).get("message").asString())
                .isEqualTo("缺少参数 description");
        assertThat(call(signed("POST", url, good.replace(",\"h5_info\":{\"type\":\"Wap\"}", "")), 400).get("message").asString())
                .isEqualTo("缺少参数 scene_info.h5_info.type");
        // notify_url：必须是带路径的绝对地址，不能带参数
        call(signed("POST", url, good.replace(notifyUrl("/pay"), "/relative/path")), 400);
        call(signed("POST", url, good.replace(notifyUrl("/pay"), "ftp://example.com/notify")), 400);
        assertThat(call(signed("POST", url, good.replace(notifyUrl("/pay"), notifyUrl("/pay") + "?a=1")), 400).get("message").asString())
                .isEqualTo("notify_url 不能携带参数");
        // 服务商商户号不对、子商户没登记
        assertThat(call(signed("POST", url, good.replace("\"sp_mchid\":\"" + SP_MCHID, "\"sp_mchid\":\"1900000002")), 400).get("code").asString())
                .isEqualTo("MCH_NOT_EXISTS");
        assertThat(call(signed("POST", url, h5Body("MOCK-unknown", "PAY20261215000004", 100, notifyUrl("/pay"))), 400).get("code").asString())
                .isEqualTo("MCH_NOT_EXISTS");
        assertThat(count("pay_order")).isZero();

        // 最大金额也能下单
        call(signed("POST", url, h5Body(subMchid, "PAY20261215000005", 9_999_999_999L, notifyUrl("/pay"))), 200);
        assertThat(queryOrder(subMchid, "PAY20261215000005").get("amount").get("total").asLong()).isEqualTo(9_999_999_999L);
    }

    @Test
    void repeatingAnUnpaidOrderReturnsTheSamePaymentUrlButChangedParametersAreRejected() throws Exception {
        String url = "/v3/pay/partner/transactions/h5";
        String body = h5Body(subMchid, "PAY20261215000006", 500, notifyUrl("/pay"));
        String first = call(signed("POST", url, body), 200).get("h5_url").asString();

        assertThat(call(signed("POST", url, body), 200).get("h5_url").asString()).isEqualTo(first);
        assertThat(count("pay_order")).isEqualTo(1);
        assertThat(call(signed("POST", url, body.replace("\"total\":500", "\"total\":600")), 400).get("code").asString())
                .isEqualTo("INVALID_REQUEST");
        assertThat(call(signed("POST", url, h5Body(otherSubMchid, "PAY20261215000006", 500, notifyUrl("/pay"))), 400).get("code").asString())
                .isEqualTo("INVALID_REQUEST");

        payAtCashier(first.substring(first.indexOf('=') + 1));
        assertThat(call(signed("POST", url, body), 400).get("code").asString()).isEqualTo("ORDERPAID");
    }

    @Test
    void jsapiOrderReturnsAPrepayIdAndRequiresAnOpenid() throws Exception {
        String url = "/v3/pay/partner/transactions/jsapi";
        String body = "{\"sp_appid\":\"" + SP_APPID + "\",\"sp_mchid\":\"" + SP_MCHID + "\",\"sub_mchid\":\"" + subMchid + "\","
                + "\"description\":\"橙子\",\"out_trade_no\":\"PAY20261215000007\",\"notify_url\":\"" + notifyUrl("/pay") + "\","
                + "\"amount\":{\"total\":800},\"payer\":{\"sp_openid\":\"oUpF8uMuAJO_M2pxb1Q9zNjWeS6o\"}}";

        assertThat(call(signed("POST", url, body.replace(",\"payer\":{\"sp_openid\":\"oUpF8uMuAJO_M2pxb1Q9zNjWeS6o\"}", "")), 400)
                .get("message").asString()).contains("二选一");
        String prepayId = call(signed("POST", url, body), 200).get("prepay_id").asString();
        assertThat(prepayId).startsWith("wx").hasSize(36);

        payAtCashier(prepayId);
        JsonNode paid = queryOrder(subMchid, "PAY20261215000007");
        assertThat(paid.get("trade_type").asString()).isEqualTo("JSAPI");
        assertThat(paid.get("payer").get("sp_openid").asString()).isEqualTo("oUpF8uMuAJO_M2pxb1Q9zNjWeS6o");
    }

    @Test
    void failingOrCancellingAtTheCashierLeavesTheOrderUnpaidAndSendsNoCallback() throws Exception {
        String prepayId = placeOrder("PAY20261215000008", 100);

        mvc.perform(post("/cashier/fail").param("prepay_id", prepayId)).andExpect(status().isOk())
                .andExpect(content().string(containsString("支付失败"))).andExpect(content().string(containsString("重新支付")));
        mvc.perform(post("/cashier/cancel").param("prepay_id", prepayId)).andExpect(status().isOk())
                .andExpect(content().string(containsString("已取消支付")));

        assertThat(queryOrder(subMchid, "PAY20261215000008").get("trade_state").asString()).isEqualTo("NOTPAY");
        assertThat(count("notification")).isZero();
        assertThat(notifications.deliverDue()).isZero();
        // 之后仍然可以支付
        payAtCashier(prepayId);
        assertThat(queryOrder(subMchid, "PAY20261215000008").get("trade_state").asString()).isEqualTo("SUCCESS");
    }

    @Test
    void closedOrdersCannotBePaidAndPaidOrdersCannotBeClosed() throws Exception {
        String closeBody = "{\"sp_mchid\":\"" + SP_MCHID + "\",\"sub_mchid\":\"" + subMchid + "\"}";
        String prepayId = placeOrder("PAY20261215000009", 100);

        assertThat(call(signed("POST", "/v3/pay/partner/transactions/out-trade-no/PAY20261215000009/close", closeBody), 204)).isNull();
        // 重复关单仍然成功
        call(signed("POST", "/v3/pay/partner/transactions/out-trade-no/PAY20261215000009/close", closeBody), 204);
        assertThat(queryOrder(subMchid, "PAY20261215000009").get("trade_state").asString()).isEqualTo("CLOSED");
        mvc.perform(post("/cashier/pay").param("prepay_id", prepayId)).andExpect(content().string(containsString("订单已关闭")));
        mvc.perform(get("/cashier").param("prepay_id", prepayId)).andExpect(content().string(containsString("订单已关闭")));
        assertThat(count("notification")).isZero();
        assertThat(call(signed("POST", "/v3/pay/partner/transactions/h5", h5Body(subMchid, "PAY20261215000009", 100, notifyUrl("/pay"))), 400)
                .get("code").asString()).isEqualTo("ORDER_CLOSED");

        payAtCashier(placeOrder("PAY20261215000010", 100));
        assertThat(call(signed("POST", "/v3/pay/partner/transactions/out-trade-no/PAY20261215000010/close", closeBody), 400)
                .get("code").asString()).isEqualTo("ORDERPAID");
        assertThat(call(signed("POST", "/v3/pay/partner/transactions/out-trade-no/NOSUCHORDER/close", closeBody), 404)
                .get("code").asString()).isEqualTo("ORDER_NOT_EXIST");
    }

    @Test
    void expiredOrdersCannotBePaid() throws Exception {
        String expire = WechatPayConvert.rfc3339(java.time.LocalDateTime.now(CLOCK).plusMinutes(10));
        String body = h5Body(subMchid, "PAY20261215000011", 100, notifyUrl("/pay")).replace("\"attach\"", "\"time_expire\":\"" + expire + "\",\"attach\"");
        String h5Url = call(signed("POST", "/v3/pay/partner/transactions/h5", body), 200).get("h5_url").asString();
        String prepayId = h5Url.substring(h5Url.indexOf('=') + 1);

        CLOCK.advance(Duration.ofMinutes(11));
        mvc.perform(post("/cashier/pay").param("prepay_id", prepayId)).andExpect(content().string(containsString("订单已超过支付时间")));
        mvc.perform(get("/cashier").param("prepay_id", prepayId)).andExpect(content().string(containsString("订单已超过支付时间")));

        // 过了支付时间不等于关单：状态仍是未支付
        assertThat(queryOrder(subMchid, "PAY20261215000011").get("trade_state").asString()).isEqualTo("NOTPAY");
        assertThat(count("notification")).isZero();
        assertThat(call(signed("POST", "/v3/pay/partner/transactions/h5", body.replace(expire, "明天")), 400).get("message").asString())
                .contains("time_expire");
    }

    @Test
    void oneSubMerchantCannotSeeCloseOrRefundAnotherSubMerchantsOrder() throws Exception {
        payAtCashier(placeOrder("PAY20261215000012", 1000));
        String unpaidPrepay = placeOrder("PAY20261215000013", 1000);

        // 查：按"不存在"处理
        assertThat(call(signed("GET", "/v3/pay/partner/transactions/out-trade-no/PAY20261215000012?sp_mchid=" + SP_MCHID
                + "&sub_mchid=" + otherSubMchid, null), 404).get("code").asString()).isEqualTo("ORDER_NOT_EXIST");
        // 关
        assertThat(call(signed("POST", "/v3/pay/partner/transactions/out-trade-no/PAY20261215000013/close",
                "{\"sp_mchid\":\"" + SP_MCHID + "\",\"sub_mchid\":\"" + otherSubMchid + "\"}"), 404).get("code").asString()).isEqualTo("ORDER_NOT_EXIST");
        assertThat(queryOrder(subMchid, "PAY20261215000013").get("trade_state").asString()).isEqualTo("NOTPAY");
        // 退
        assertThat(call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000012", "RF-OTHER-1", 100, 1000)
                .replace("\"sub_mchid\":\"" + subMchid, "\"sub_mchid\":\"" + otherSubMchid)), 404).get("code").asString()).isEqualTo("RESOURCE_NOT_EXISTS");
        assertThat(count("pay_refund")).isZero();
        // 查退款
        call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000012", "RF-MINE-1", 100, 1000)), 200);
        assertThat(call(signed("GET", "/v3/refund/domestic/refunds/RF-MINE-1?sub_mchid=" + otherSubMchid, null), 404).get("code").asString())
                .isEqualTo("RESOURCE_NOT_EXISTS");
        call(signed("GET", "/v3/refund/domestic/refunds/RF-MINE-1?sub_mchid=" + subMchid, null), 200);
        assertThat(unpaidPrepay).isNotBlank();
    }

    @Test
    void refundIsAcceptedAsProcessingThenSucceedsAndSendsACallback() throws Exception {
        payAtCashier(placeOrder("PAY20261215000014", 1000));
        notifications.deliverDue();
        CALLBACKS.clear();
        String transactionId = queryOrder(subMchid, "PAY20261215000014").get("transaction_id").asString();

        JsonNode accepted = call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000014", "RF20261215000001", 300, 1000)), 200);
        assertThat(accepted.get("status").asString()).isEqualTo("PROCESSING");
        assertThat(accepted.get("refund_id").asString()).matches("5030\\d{25}");
        assertThat(accepted.get("out_refund_no").asString()).isEqualTo("RF20261215000001");
        assertThat(accepted.get("transaction_id").asString()).isEqualTo(transactionId);
        assertThat(accepted.get("amount").get("refund").asLong()).isEqualTo(300);
        assertThat(accepted.get("amount").get("total").asLong()).isEqualTo(1000);
        assertThat(accepted.has("success_time")).isFalse();
        assertThat(queryOrder(subMchid, "PAY20261215000014").get("trade_state").asString()).isEqualTo("REFUND");

        // 同一退款单号重复提交：只退一笔
        JsonNode again = call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000014", "RF20261215000001", 300, 1000)), 200);
        assertThat(again.get("refund_id").asString()).isEqualTo(accepted.get("refund_id").asString());
        assertThat(count("pay_refund")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT refunded FROM pay_order WHERE out_trade_no = 'PAY20261215000014'").query(Long.class).single()).isEqualTo(300);
        assertThat(call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000014", "RF20261215000001", 400, 1000)), 400)
                .get("code").asString()).isEqualTo("INVALID_REQUEST");

        // 后台任务：退款成功 + 推送
        assertThat(payService.settleRefunds()).isEqualTo(1);
        assertThat(payService.settleRefunds()).isZero();
        notifications.deliverDue();
        assertThat(CALLBACKS).hasSize(1);
        assertThat(CALLBACKS.get(0).path()).isEqualTo("/refund");
        JsonNode envelope = json.readTree(CALLBACKS.get(0).body());
        assertThat(envelope.get("event_type").asString()).isEqualTo("REFUND.SUCCESS");
        assertThat(envelope.get("resource").get("original_type").asString()).isEqualTo("refund");
        JsonNode refund = verifyAndDecrypt(CALLBACKS.get(0));
        assertThat(refund.get("sp_mchid").asString()).isEqualTo(SP_MCHID);
        assertThat(refund.get("sub_mchid").asString()).isEqualTo(subMchid);
        assertThat(refund.get("out_trade_no").asString()).isEqualTo("PAY20261215000014");
        assertThat(refund.get("out_refund_no").asString()).isEqualTo("RF20261215000001");
        assertThat(refund.get("refund_id").asString()).isEqualTo(accepted.get("refund_id").asString());
        assertThat(refund.get("refund_status").asString()).isEqualTo("SUCCESS");
        assertThat(refund.get("amount").get("refund").asLong()).isEqualTo(300);
        assertThat(refund.get("amount").get("payer_refund").asLong()).isEqualTo(300);

        JsonNode queried = call(signed("GET", "/v3/refund/domestic/refunds/RF20261215000001?sub_mchid=" + subMchid, null), 200);
        assertThat(queried.get("status").asString()).isEqualTo("SUCCESS");
        assertThat(queried.get("success_time").asString()).isEqualTo(refund.get("success_time").asString());
        assertThat(call(signed("GET", "/v3/refund/domestic/refunds/NOSUCH?sub_mchid=" + subMchid, null), 404).get("code").asString())
                .isEqualTo("RESOURCE_NOT_EXISTS");
    }

    @Test
    void refundsCannotExceedTheOrderAmountOrTargetUnpaidOrders() throws Exception {
        payAtCashier(placeOrder("PAY20261215000015", 1000));
        String url = "/v3/refund/domestic/refunds";

        // 订单金额对不上、超额、0 元
        assertThat(call(signed("POST", url, refundBody("PAY20261215000015", "RF-A", 100, 999)), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        assertThat(call(signed("POST", url, refundBody("PAY20261215000015", "RF-A", 1001, 1000)), 400).get("message").asString())
                .isEqualTo("退款金额超过可退金额");
        call(signed("POST", url, refundBody("PAY20261215000015", "RF-A", 0, 1000)), 400);
        assertThat(count("pay_refund")).isZero();
        // 分两次退完，第三次超额
        call(signed("POST", url, refundBody("PAY20261215000015", "RF-A", 600, 1000)), 200);
        call(signed("POST", url, refundBody("PAY20261215000015", "RF-B", 400, 1000)), 200);
        assertThat(call(signed("POST", url, refundBody("PAY20261215000015", "RF-C", 1, 1000)), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        assertThat(jdbc.sql("SELECT refunded FROM pay_order WHERE out_trade_no = 'PAY20261215000015'").query(Long.class).single()).isEqualTo(1000);
        // 用微信支付订单号也能退（已退完所以超额）；未支付、不存在的订单不能退
        String transactionId = queryOrder(subMchid, "PAY20261215000015").get("transaction_id").asString();
        assertThat(call(signed("POST", url, refundBody("PAY20261215000015", "RF-D", 1, 1000)
                .replace("\"out_trade_no\":\"PAY20261215000015\"", "\"transaction_id\":\"" + transactionId + "\"")), 400).get("message").asString())
                .isEqualTo("退款金额超过可退金额");
        placeOrder("PAY20261215000016", 1000);
        assertThat(call(signed("POST", url, refundBody("PAY20261215000016", "RF-E", 1, 1000)), 404).get("code").asString()).isEqualTo("RESOURCE_NOT_EXISTS");
        assertThat(call(signed("POST", url, refundBody("NOSUCHORDER", "RF-F", 1, 1000)), 404).get("code").asString()).isEqualTo("RESOURCE_NOT_EXISTS");
        assertThat(call(signed("POST", url, refundBody("PAY20261215000015", "RF-G", 1, 1000).replace("\"out_trade_no\":\"PAY20261215000015\",", "")), 400)
                .get("message").asString()).contains("二选一");
        assertThat(count("pay_refund")).isEqualTo(2);
    }

    @Test
    void failedCallbacksAreRetriedOnScheduleThenGiveUp() throws Exception {
        callbackStatus = 500;
        payAtCashier(placeOrder("PAY20261215000017", 100));

        // 首次推送失败
        assertThat(notifications.deliverDue()).isEqualTo(1);
        assertThat(CALLBACKS).hasSize(1);
        assertThat(notificationStatus()).isEqualTo("PENDING");
        // 15 秒内不重试
        CLOCK.advance(Duration.ofSeconds(14));
        assertThat(notifications.deliverDue()).isZero();
        // 15s → 第 2 次
        CLOCK.advance(Duration.ofSeconds(1));
        assertThat(notifications.deliverDue()).isEqualTo(1);
        // 再 15s → 第 3 次
        CLOCK.advance(Duration.ofSeconds(14));
        assertThat(notifications.deliverDue()).isZero();
        CLOCK.advance(Duration.ofSeconds(1));
        assertThat(notifications.deliverDue()).isEqualTo(1);
        // 再 30s → 第 4 次，之后重试间隔用完，不再推送
        CLOCK.advance(Duration.ofSeconds(29));
        assertThat(notifications.deliverDue()).isZero();
        CLOCK.advance(Duration.ofSeconds(1));
        assertThat(notifications.deliverDue()).isEqualTo(1);
        assertThat(notificationStatus()).isEqualTo("FAILED");
        CLOCK.advance(Duration.ofDays(2));
        assertThat(notifications.deliverDue()).isZero();
        assertThat(CALLBACKS).hasSize(4);

        // 每次推送：通知 ID 和报文不变，随机串和签名重新生成，且都能验签
        assertThat(CALLBACKS).extracting(Callback::body).containsOnly(CALLBACKS.get(0).body());
        assertThat(CALLBACKS).extracting(c -> c.headers().get("Wechatpay-Nonce")).doesNotHaveDuplicates();
        assertThat(CALLBACKS).extracting(c -> c.headers().get("Wechatpay-Signature")).doesNotHaveDuplicates();
        assertThat(CALLBACKS.get(3).headers().get("Wechatpay-Timestamp")).isNotEqualTo(CALLBACKS.get(0).headers().get("Wechatpay-Timestamp"));
        for (Callback callback : CALLBACKS) {
            assertThat(verifyAndDecrypt(callback).get("out_trade_no").asString()).isEqualTo("PAY20261215000017");
        }
        // 每次的请求和应答都记下来了
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notify_attempt WHERE success = 0 AND manual = 0 AND response_status = 500 "
                + "AND response_body LIKE '%FAIL%'").query(Long.class).single()).isEqualTo(4);
        // 订单本身不受回调失败影响
        assertThat(queryOrder(subMchid, "PAY20261215000017").get("trade_state").asString()).isEqualTo("SUCCESS");
    }

    @Test
    void aRetrySucceedsOnceTheMerchantRecoversAnd204CountsAsSuccess() throws Exception {
        callbackStatus = 503;
        payAtCashier(placeOrder("PAY20261215000018", 100));
        notifications.deliverDue();
        assertThat(notificationStatus()).isEqualTo("PENDING");

        callbackStatus = 204;
        CLOCK.advance(Duration.ofSeconds(15));
        assertThat(notifications.deliverDue()).isEqualTo(1);
        assertThat(notificationStatus()).isEqualTo("SUCCESS");
        CLOCK.advance(Duration.ofHours(1));
        assertThat(notifications.deliverDue()).isZero();
        assertThat(CALLBACKS).hasSize(2);
    }

    @Test
    void unreachableNotifyUrlIsRecordedAsAFailedAttempt() throws Exception {
        // 端口 1 上没有服务
        String h5Url = call(signed("POST", "/v3/pay/partner/transactions/h5",
                h5Body(subMchid, "PAY20261215000019", 100, "http://127.0.0.1:1/pay")), 200).get("h5_url").asString();
        payAtCashier(h5Url.substring(h5Url.indexOf('=') + 1));

        assertThat(notifications.deliverDue()).isEqualTo(1);
        assertThat(notificationStatus()).isEqualTo("PENDING");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notify_attempt WHERE success = 0 AND response_status IS NULL AND error IS NOT NULL")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void consoleShowsOrdersRefundsAndCallbacksAndCanResendACallback() throws Exception {
        payAtCashier(placeOrder("PAY20261215000020", 4_200));
        notifications.deliverDue();
        call(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000020", "RF20261215000020", 200, 4_200)), 200);
        String notifyId = jdbc.sql("SELECT notify_id FROM notification").query(String.class).single();

        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("橙子水果店")))
                .andExpect(content().string(containsString("PAY20261215000020")))
                .andExpect(content().string(containsString("¥42.00")))
                .andExpect(content().string(containsString("RF20261215000020")))
                .andExpect(content().string(containsString("¥2.00")))
                .andExpect(content().string(containsString("TRANSACTION.SUCCESS")))
                .andExpect(content().string(containsString("Wechatpay-Signature")))
                .andExpect(content().string(containsString("HTTP 200")))
                .andExpect(content().string(containsString("/console/notifications/" + notifyId + "/resend")));

        // 重发：对方再收到一次同样的通知（测试幂等用），签名是新的
        mvc.perform(post("/console/notifications/" + notifyId + "/resend")).andExpect(status().isSeeOther());
        assertThat(CALLBACKS).hasSize(2);
        assertThat(CALLBACKS.get(1).body()).isEqualTo(CALLBACKS.get(0).body());
        assertThat(CALLBACKS.get(1).headers().get("Wechatpay-Signature")).isNotEqualTo(CALLBACKS.get(0).headers().get("Wechatpay-Signature"));
        assertThat(verifyAndDecrypt(CALLBACKS.get(1)).get("out_trade_no").asString()).isEqualTo("PAY20261215000020");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notify_attempt WHERE manual = 1 AND success = 1").query(Long.class).single()).isEqualTo(1);
        mvc.perform(get("/")).andExpect(content().string(containsString("手动重发")));

        mvc.perform(post("/console/notifications/no-such-id/resend")).andExpect(status().isSeeOther());
        assertThat(CALLBACKS).hasSize(2);
    }

    @Test
    void manualResendOfAFailedCallbackMarksItDeliveredWhenTheMerchantAnswersOk() throws Exception {
        callbackStatus = 500;
        payAtCashier(placeOrder("PAY20261215000021", 100));
        notifications.deliverDue();
        String notifyId = jdbc.sql("SELECT notify_id FROM notification").query(String.class).single();

        // 对方还在报错：重发失败，状态不变，自动重试照常
        assertThat(notifications.resend(notifyId)).contains(false);
        assertThat(notificationStatus()).isEqualTo("PENDING");
        callbackStatus = 200;
        assertThat(notifications.resend(notifyId)).contains(true);
        assertThat(notificationStatus()).isEqualTo("SUCCESS");
        CLOCK.advance(Duration.ofHours(1));
        assertThat(notifications.deliverDue()).isZero();
        assertThat(CALLBACKS).hasSize(3);
    }

    @Test
    void pagesEscapeHtml() throws Exception {
        String sub = createSubMerchant("{\"name\":\"<script>alert(1)</script>\"}");
        String body = h5Body(sub, "PAY20261215000022", 100, notifyUrl("/pay")).replace("橙子 5 斤", "<img src=x onerror=alert(2)>");
        String h5Url = call(signed("POST", "/v3/pay/partner/transactions/h5", body), 200).get("h5_url").asString();
        String prepayId = h5Url.substring(h5Url.indexOf('=') + 1);

        mvc.perform(get("/cashier").param("prepay_id", prepayId).param("redirect_url", "javascript:alert(3)"))
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
                .andExpect(content().string(not(containsString("<img src=x"))))
                .andExpect(content().string(not(containsString("javascript:alert(3)"))));
        mvc.perform(get("/").param("msg", "<b>x</b>"))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
                .andExpect(content().string(not(containsString("<img src=x"))))
                .andExpect(content().string(not(containsString("<b>x</b>"))));
        mvc.perform(get("/cashier").param("prepay_id", "\"><b>x")).andExpect(status().isNotFound())
                .andExpect(content().string(containsString("订单不存在")));
        // 支付后带回商户页面的链接：只接受 http(s)
        mvc.perform(post("/cashier/pay").param("prepay_id", prepayId).param("redirect_url", "https://shop.example.com/orders/1?a=1&b=2"))
                .andExpect(content().string(containsString("href=\"https://shop.example.com/orders/1?a=1&amp;b=2\"")));
    }

    @Test
    void subMerchantsCanBeGeneratedOrRegisteredWithAGivenId() throws Exception {
        JsonNode generated = call(signed("POST", "/mock/v1/sub-merchants", "{\"name\":\"新店\"}"), 200);
        assertThat(generated.get("sub_mchid").asString()).matches("19\\d{8}");
        assertThat(generated.get("name").asString()).isEqualTo("新店");

        // 指定子商户号：给已有的占位值补登记；重复登记原样返回
        assertThat(createSubMerchant("{\"name\":\"橙子\",\"sub_mchid\":\"MOCK-orange\"}")).isEqualTo("MOCK-orange");
        JsonNode again = call(signed("POST", "/mock/v1/sub-merchants", "{\"name\":\"改名\",\"sub_mchid\":\"MOCK-orange\"}"), 200);
        assertThat(again.get("name").asString()).isEqualTo("橙子");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sub_merchant WHERE sub_mchid = 'MOCK-orange'").query(Long.class).single()).isEqualTo(1);
        call(signed("POST", "/v3/pay/partner/transactions/h5", h5Body("MOCK-orange", "PAY20261215000023", 100, notifyUrl("/pay"))), 200);

        assertThat(call(signed("POST", "/mock/v1/sub-merchants", "{\"sub_mchid\":\"有 空格\"}"), 400).get("code").asString()).isEqualTo("PARAM_ERROR");
        // 需要签名
        mvc.perform(post("/mock/v1/sub-merchants").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        // 网页上也能登记
        mvc.perform(post("/console/sub-merchants").param("name", "网页登记的店").param("sub_mchid", "MOCK-web")).andExpect(status().isSeeOther());
        mvc.perform(get("/")).andExpect(content().string(containsString("网页登记的店"))).andExpect(content().string(containsString("MOCK-web")));
    }

    @Test
    void concurrentPaymentsOfOneOrderProduceExactlyOneCallback() throws Exception {
        String prepayId = placeOrder("PAY20261215000024", 100);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<PayResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return payService.pay(prepayId);
                }));
            }
            start.countDown();
            List<PayResult> results = new ArrayList<>();
            for (Future<PayResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(results).filteredOn(r -> r == PayResult.PAID).hasSize(1);
            assertThat(results).filteredOn(r -> r == PayResult.ALREADY_PAID).hasSize(threads - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("notification")).isEqualTo(1);
        notifications.deliverDue();
        assertThat(CALLBACKS).hasSize(1);
    }

    @Test
    void concurrentRefundsNeverExceedTheOrderAmount() throws Exception {
        payAtCashier(placeOrder("PAY20261215000025", 1000));
        int threads = 8;
        // 先在主线程把请求签好：每个 400 分，最多只能成功 2 个
        List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            requests.add(signed("POST", "/v3/refund/domestic/refunds", refundBody("PAY20261215000025", "RF-CONC-" + i, 400, 1000)));
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (MockHttpServletRequestBuilder request : requests) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(s -> s == 200).hasSize(2);
            assertThat(statuses).filteredOn(s -> s == 400).hasSize(threads - 2);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.sql("SELECT COALESCE(SUM(refund), 0) FROM pay_refund").query(Long.class).single()).isEqualTo(800);
        assertThat(jdbc.sql("SELECT refunded FROM pay_order WHERE out_trade_no = 'PAY20261215000025'").query(Long.class).single()).isEqualTo(800);
    }
}
